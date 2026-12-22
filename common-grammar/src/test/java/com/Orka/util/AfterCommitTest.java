package com.Orka.util;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class AfterCommitTest {

    @Test
    void runsImmediatelyWithoutATransaction() {
        AtomicInteger calls = new AtomicInteger();
        AfterCommit.run(calls::incrementAndGet);
        assertThat(calls).hasValue(1);
    }

    @Test
    void waitsForTheCommitInsideATransaction() {
        AtomicInteger calls = new AtomicInteger();
        TransactionSynchronizationManager.initSynchronization();
        try {
            AfterCommit.run(calls::incrementAndGet);
            assertThat(calls).hasValue(0);
            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
            assertThat(calls).hasValue(1);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }
}
