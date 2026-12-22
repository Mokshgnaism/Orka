package com.Orka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EntityScan(basePackages = "com.Orka")
@EnableScheduling
public class AuthorizationManagerApplication {
    public static void main(String[] args) {
        SpringApplication.run(AuthorizationManagerApplication.class, args);
    }
}
