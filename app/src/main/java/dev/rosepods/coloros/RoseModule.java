package dev.rosepods.coloros;

import android.app.Application;
import android.app.Instrumentation;
import android.util.Log;

import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

public final class RoseModule extends XposedModule {
    static final String TAG = "RosePodsColorOS";
    static final String ID = "dev.rosepods.coloros";
    static final String BLUETOOTH = "com.android.bluetooth";
    static final String ACCESSORY = "com.heytap.accessory";
    static final String MY_DEVICES = "com.heytap.mydevices";
    static final String WIRELESS_SETTINGS = "com.oplus.wirelesssettings";

    private final AtomicBoolean initialized = new AtomicBoolean();
    private String processName;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        String host = param.getPackageName();
        if (!param.isFirstPackage() || processName == null
                || (!host.equals(processName) && !processName.startsWith(host + ":"))) return;
        try {
            switch (host) {
                case BLUETOOTH -> {
                    if (!host.equals(processName)) return;
                    hook(Instrumentation.class.getDeclaredMethod(
                        "callApplicationOnCreate", Application.class)).intercept(chain -> {
                    Object result = chain.proceed();
                    Application app = (Application) chain.getArg(0);
                    if (BLUETOOTH.equals(app.getPackageName()) && initialized.compareAndSet(false, true)) {
                        try {
                            new BluetoothHost(app).listen();
                        } catch (RuntimeException e) {
                            Log.w(TAG, "Unable to register connection listener", e);
                        }
                    }
                    return result;
                    });
                }
                case ACCESSORY -> {
                    NativePopup.installArtwork(this);
                    log(Log.INFO, TAG, "Quick Connect artwork ready in " + processName);
                }
                case MY_DEVICES -> new DevicePanel(this, param.getClassLoader()).install();
                case WIRELESS_SETTINGS -> new WirelessDevicePanel(this, param.getClassLoader()).install();
                default -> { }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(TAG, "Unsupported host " + host, e);
        }
    }
}
