package com.rhrosa.automation;

import org.springframework.boot.SpringApplication;

public class TestAutomationApplication {

	public static void main(String[] args) {
		SpringApplication.from(AutomationApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
