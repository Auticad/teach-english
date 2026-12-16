package io.github.auticad.teachenglish;

import io.github.auticad.teachenglish.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class TeachEnglishApplication {

    public static void main(String[] args) {
        SpringApplication.run(TeachEnglishApplication.class, args);
    }
}
