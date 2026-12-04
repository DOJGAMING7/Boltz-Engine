package com.boltz.engine;

import android.app.Application;
import android.content.Context;

import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.configuration.ClientConfiguration;

/**
 * Host application for Boltz Engine.
 *
 * BlackBox/Bcore is initialized here in the backend only. No VM screen or
 * VM controls are exposed by this class.
 */
public class BoltzApp extends Application {
    private static final String TAG = "INIT";

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        BoltzLog.init(base);
        BoltzLog.i(TAG, "attachBaseContext start pkg=" + base.getPackageName());

        try {
            BlackBoxCore.get().closeCodeInit();
        } catch (Throwable error) {
            BoltzLog.w(TAG, "closeCodeInit failed: " + error.getMessage());
        }

        try {
            BlackBoxCore.get().onBeforeMainApplicationAttach(this, base);
        } catch (Throwable error) {
            BoltzLog.e(TAG, "onBeforeMainApplicationAttach failed", error);
        }

        try {
            BlackBoxCore.get().doAttachBaseContext(base, new BoltzClientConfiguration(base.getPackageName()));
            BoltzLog.i(TAG, "doAttachBaseContext complete");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "doAttachBaseContext failed", error);
        }

        try {
            BlackBoxCore.get().onAfterMainApplicationAttach(this, base);
            BoltzLog.i(TAG, "onAfterMainApplicationAttach complete");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "onAfterMainApplicationAttach failed", error);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        BoltzLog.i(TAG, "onCreate start");
        try {
            BlackBoxCore.get().doCreate();
            BoltzLog.i(TAG, "BlackBox doCreate complete");
        } catch (Throwable error) {
            BoltzLog.e(TAG, "BlackBox doCreate failed", error);
        }
    }

    private static final class BoltzClientConfiguration extends ClientConfiguration {
        private final String hostPackageName;

        BoltzClientConfiguration(String hostPackageName) {
            this.hostPackageName = hostPackageName;
        }

        @Override
        public String getHostPackageName() {
            return hostPackageName;
        }

        @Override
        public boolean isHideRoot() {
            return false;
        }

        @Override
        public boolean isEnableDaemonService() {
            return false;
        }

        @Override
        public boolean isUseVpnNetwork() {
            return false;
        }

        @Override
        public boolean isDisableFlagSecure() {
            return false;
        }
    }
}
