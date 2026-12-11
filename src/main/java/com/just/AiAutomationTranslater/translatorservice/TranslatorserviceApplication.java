package com.just.AiAutomationTranslater.translatorservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class TranslatorserviceApplication {

	static void main(String[] args) {
		SpringApplication.run(TranslatorserviceApplication.class, args);
	}

}
