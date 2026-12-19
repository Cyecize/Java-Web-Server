package com.cyecize.solet;

public interface HttpSolet {

    void init(SoletConfig soletConfig);

    void service(HttpSoletRequest request, HttpSoletResponse response) throws Exception;

    boolean isInitialized();

    boolean hasIntercepted();

    SoletConfig getSoletConfig();

    /**
     * Called in a {@code finally} block after {@link #service(HttpSoletRequest, HttpSoletResponse)}
     * and {@link #hasIntercepted()} complete on the current request thread, allowing per-thread cleanup.
     */
    default void afterService() {
    }

    /**
     * Called when the server shuts down gracefully so the solet can release resources and invoke {@code @PreDestroy}.
     */
    default void destroy() {
    }
}
