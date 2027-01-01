package com.yg.eggy165;

import android.app.Application;

import com.yg.eggy165.backend.LspBridge;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * 应用进程入口：在 Application.onCreate 注册 libxposed-service 监听。
 * LSPosed daemon 会在本 App 进程启动时通过 XposedProvider 把 XposedService binder 递进来；
 * 提前注册可以接住「binder 先到」的情况（helper 会缓存后回放）。
 */
public class EggyApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(XposedService service) {
                    LspBridge.onServiceBind(service);
                }

                @Override
                public void onServiceDied(XposedService service) {
                    LspBridge.onServiceDied(service);
                }
            });
        } catch (Throwable t) {
            LspBridge.setError("service: " + t);
        }
    }
}
