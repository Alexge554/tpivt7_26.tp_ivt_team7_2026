package ru.ssau.autoreview;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class AutoreviewApplication {

	public static void main(String[] args) {
		SpringApplication.run(AutoreviewApplication.class, args);
	}

}
