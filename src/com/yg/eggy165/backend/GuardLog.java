package com.yg.eggy165.backend;

/** 后端日志出口：LSPosed 里写到 XposedBridge，App 里写到界面。 */
public interface GuardLog {
    void log(String line);
}
