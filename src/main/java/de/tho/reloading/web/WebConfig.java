package de.tho.reloading.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Spring MVC: the format of dates per request, see {@link DateFormatInterceptor}. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final DateFormatInterceptor dateFormat;

    public WebConfig(DateFormatInterceptor dateFormat) {
        this.dateFormat = dateFormat;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(dateFormat);
    }
}
