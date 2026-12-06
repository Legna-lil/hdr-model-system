package com.hdr.backend.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Serves the built Vue client from an external directory when it is present.
 *
 * <p>The directory is deliberately outside the JAR so the same backend can run
 * locally (no client) or on a server (client copied next to the JAR). API
 * controllers keep priority over this catch-all resource handler.</p>
 */
@Configuration
public class WebUiConfig implements WebMvcConfigurer {
    private static final Logger log = LoggerFactory.getLogger(WebUiConfig.class);

    private final Path staticDir;

    public WebUiConfig(@Value("${app.web.static-dir:./web}") String staticDir) {
        this.staticDir = Path.of(staticDir).toAbsolutePath().normalize();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        if (!Files.isDirectory(staticDir)) {
            log.info("Web UI directory is absent ({}); running API only", staticDir);
            return;
        }
        String location = staticDir.toUri().toString();
        if (!location.endsWith("/")) location += "/";
        registry.addResourceHandler("/**")
                .addResourceLocations(location)
                .setCachePeriod(3600);
        log.info("Serving Web UI from {}", staticDir);
    }
}
