package br.com.duplicataescritural.worker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@SpringBootApplication(scanBasePackages = {"br.com.duplicataescritural.worker", "br.com.duplicataescritural.signataria"})
@EntityScan("br.com.duplicataescritural.signataria")
@EnableJpaRepositories("br.com.duplicataescritural.signataria")
public class SignatariaWorkerApplication {
    public static void main(String[] args) {
        SpringApplication.run(SignatariaWorkerApplication.class, args);
    }
}
