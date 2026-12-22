package com.Orka.authorization;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.SmartTransactionObject;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Callers (RunManager services) run require() inside their own transaction and turn a denial
 * into a 403/404 response. The denial must not poison that outer transaction, or its commit
 * throws UnexpectedRollbackException and the client gets a 500.
 */
class AuthorizationTransactionTest {

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext(Config.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void deniedRequireCaughtByTheCallerDoesNotRollBackTheCallersTransaction() {
        CallingService caller = context.getBean(CallingService.class);

        assertThat(caller.statusFor("mallory")).isEqualTo(404);
    }

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean
        PlatformTransactionManager transactionManager() {
            return new InMemoryTransactionManager();
        }

        @Bean
        HeldRoleCollector collector() {
            HeldRoleCollector collector = mock(HeldRoleCollector.class);
            when(collector.rolesByUser(any())).thenReturn(Optional.empty());
            return collector;
        }

        @Bean
        JpaAuthorizationService authorizationService(HeldRoleCollector collector) {
            return new JpaAuthorizationService(collector);
        }

        @Bean
        CallingService callingService(AuthorizationService authorizationService) {
            return new CallingService(authorizationService);
        }
    }

    @Transactional
    static class CallingService {
        private final AuthorizationService authorizationService;

        CallingService(AuthorizationService authorizationService) {
            this.authorizationService = authorizationService;
        }

        public int statusFor(String username) {
            try {
                authorizationService.require(username, Action.VIEW, ResourceRef.taskRun(UUID.randomUUID()));
                return 200;
            } catch (AuthorizationException e) {
                return e.statusCode();
            }
        }
    }

    /** Minimal transaction manager that tracks participation and global rollback-only like a JPA one. */
    static class InMemoryTransactionManager extends AbstractPlatformTransactionManager {
        private final ThreadLocal<Tx> current = new ThreadLocal<>();

        static class Tx implements SmartTransactionObject {
            boolean rollbackOnly;

            @Override
            public boolean isRollbackOnly() {
                return rollbackOnly;
            }

            @Override
            public void flush() {
            }
        }

        /** Per-call transaction object; like JpaTransactionObject it exposes the shared rollback-only flag. */
        static class Handle implements SmartTransactionObject {
            Tx tx;

            Handle(Tx tx) {
                this.tx = tx;
            }

            @Override
            public boolean isRollbackOnly() {
                return tx != null && tx.isRollbackOnly();
            }

            @Override
            public void flush() {
            }
        }

        @Override
        protected Object doGetTransaction() {
            return new Handle(current.get());
        }

        @Override
        protected boolean isExistingTransaction(Object transaction) {
            return ((Handle) transaction).tx != null;
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            Tx tx = new Tx();
            ((Handle) transaction).tx = tx;
            current.set(tx);
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
            current.remove();
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
            current.remove();
        }

        @Override
        protected void doSetRollbackOnly(DefaultTransactionStatus status) {
            current.get().rollbackOnly = true;
        }
    }
}
