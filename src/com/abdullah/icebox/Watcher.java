package com.abdullah.icebox;

/** Live state of the "freeze after use" watcher, shared inside the app process. */
final class Watcher {

    static volatile boolean serviceRunning = false;
    static volatile long lastCheckMs = 0L;
    static volatile String lastNote = "";

    private Watcher() {
    }
}
