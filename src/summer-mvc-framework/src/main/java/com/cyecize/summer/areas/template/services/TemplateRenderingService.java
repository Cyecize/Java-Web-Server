package com.cyecize.summer.areas.template.services;

import com.cyecize.summer.areas.routing.exceptions.ViewNotFoundException;
import com.cyecize.summer.areas.startup.services.DependencyContainer;
import com.cyecize.summer.common.models.Model;

/**
 * Pluggable view rendering SPI. Summer provides {@link TemplateRenderingTwigService} by default;
 * applications can supply their own {@code @Service} or {@code @Bean @Primary} implementation
 * (e.g., Thymeleaf, Freemarker, Pebble) and Summer will automatically initialize and use it.
 */
public interface TemplateRenderingService {

    default void initialize(DependencyContainer dependencyContainer) {
    }

    String render(String view, Model model) throws ViewNotFoundException;
}
