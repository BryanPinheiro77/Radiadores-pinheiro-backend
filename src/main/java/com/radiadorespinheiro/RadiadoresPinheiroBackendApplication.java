package com.radiadorespinheiro;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.core.Ordered;

@SpringBootApplication
@EnableCaching(order = Ordered.HIGHEST_PRECEDENCE)
public class RadiadoresPinheiroBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(RadiadoresPinheiroBackendApplication.class, args);
	}

}
