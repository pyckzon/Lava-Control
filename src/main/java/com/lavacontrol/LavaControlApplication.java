package com.lavacontrol;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

import com.lavacontrol.shared.LavaBusinessProperties;
import com.lavacontrol.shared.LavaDomicilioProperties;

@SpringBootApplication
@EnableConfigurationProperties({ LavaBusinessProperties.class, LavaDomicilioProperties.class })
public class LavaControlApplication {

	public static void main(String[] args) {
		SpringApplication.run(LavaControlApplication.class, args);
	}

}
