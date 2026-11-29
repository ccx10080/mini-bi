package com.minibi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;

@SpringBootApplication
@EnableCaching
public class MiniBiApplication {

    public static void main(String[] args) {
        SpringApplication.run(MiniBiApplication.class, args);
    }
}
