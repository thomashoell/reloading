package de.tho.reloading.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Jobs that run on their own, e.g. emptying the trash of what was deleted long enough ago. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
