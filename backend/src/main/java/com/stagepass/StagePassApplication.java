package com.stagepass;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class StagePassApplication {

    public static void main(String[] args) {
        SpringApplication.run(StagePassApplication.class, args);
    }
}
