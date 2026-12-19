package com.cyecize.javache.core;

import java.io.IOException;

public interface Server {

    void run() throws IOException;

    default void stop() {
    }

    default boolean isRunning() {
        return false;
    }

    default int getLocalPort() {
        return -1;
    }
}
