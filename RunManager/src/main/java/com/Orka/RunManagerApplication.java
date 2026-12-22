package com.Orka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.kafka.annotation.EnableKafka;


@SpringBootApplication
@EntityScan(basePackages = "com.Orka")
@EnableKafka
@org.springframework.scheduling.annotation.EnableScheduling
public class RunManagerApplication {
    public static void main(String[] args) {
       SpringApplication.run(RunManagerApplication.class, args);
    }
}
