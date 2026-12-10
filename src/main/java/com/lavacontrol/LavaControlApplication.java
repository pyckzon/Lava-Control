package com.lavacontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.lavacontrol.shared.LavaBusinessProperties;

@SpringBootApplication
@EnableConfigurationProperties(LavaBusinessProperties.class)
public class LavaControlApplication {

	public static void main(String[] args) {
		SpringApplication.run(LavaControlApplication.class, args);
	}

}
