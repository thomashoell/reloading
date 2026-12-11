package de.tho.reloading.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(TricklerProperties.class)
public class TricklerConfig {
}
