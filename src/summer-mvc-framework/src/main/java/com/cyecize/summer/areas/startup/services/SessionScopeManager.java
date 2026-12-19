package com.cyecize.summer.areas.startup.services;

import com.cyecize.ioc.models.ServiceDetails;
import com.cyecize.solet.HttpSoletRequest;

public interface SessionScopeManager {

    void initialize(DependencyContainer dependencyContainer);

    /**
     * Resolves (or lazily creates) the session-scoped instance for {@code serviceDetails}
     * bound to {@code request}'s session without mutating shared container state.
     */
    Object getSessionScopedInstance(ServiceDetails serviceDetails, HttpSoletRequest request);

    /**
     * @deprecated Session-scoped beans are now resolved lazily and thread-safely via {@code SessionScopeProvider}.
     */
    @Deprecated
    default void setSessionScopedServices(HttpSoletRequest request) {
    }
}
