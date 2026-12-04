// SPDX-License-Identifier: GPL-3.0-only
// Derived from HuaweiPods ColorOS by ByteJuno and contributors (ColorOsSystemBatteryBridge.kt).
// Modified for RosePods ColorOS, 2026-12-04. See NOTICE for the upstream revision.
package dev.rosepods.coloros;

import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.util.Log;

import java.lang.reflect.Method;

final class PlatformBattery {
    static final String ACTION_LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    static final String EXTRA_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL";

    private final ClassLoader loader;
    private Object oplusFeature;
    private Method notifyBattery;
    private boolean reportedUnavailable;

    PlatformBattery(Context context) { loader = context.getClassLoader(); }

    static int currentLevel(BluetoothDevice device) {
        try {
            Object value = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(device);
            if (value instanceof Integer level && level >= 0 && level <= 100) return level;
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return -1;
    }

    void publish(BluetoothDevice device, Battery battery) {
        int[] info = {battery.left(), battery.right(), battery.box(),
                charge(battery, battery.left(), 1), charge(battery, battery.right(), 2), charge(battery, battery.box(), 4)};
        publishOplus(device, info);
        int level = battery.earLevel();
        if (level >= 0) publishAndroid(device, level);
    }

    void clear(BluetoothDevice device) {
        publishOplus(device, new int[] {-1, -1, -1, -1, -1, -1});
        publishAndroid(device, -1);
    }

    private static int charge(Battery battery, int level, int mask) {
        if (level < 0) return 4;
        return (battery.chargingMask() & mask) != 0 ? 1 : 2;
    }

    private void publishOplus(BluetoothDevice device, int[] levels) {
        try {
            if (oplusFeature == null) {
                Class<?> remote = Class.forName("com.oplus.bluetooth.common.interfaces.IOplusRemoteDevice", false, loader);
                Class<?> feature = Class.forName("com.oplus.bluetooth.common.IOplusCommonFeature", false, loader);
                Class<?> cache = Class.forName("com.oplus.bluetooth.common.OplusFeatureCache", false, loader);
                Method notify = remote.getMethod("notifyBatteryLevelChanged", BluetoothDevice.class, int[].class);
                Object instance = cache.getMethod("get", feature).invoke(null, remote.getField("DEFAULT").get(null));
                if (instance == null) return;
                notifyBattery = notify;
                oplusFeature = instance;
            }
            notifyBattery.invoke(oplusFeature, device, levels);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!reportedUnavailable) Log.i(RoseModule.TAG, "ColorOS battery extension unavailable");
            reportedUnavailable = true;
        }
    }

    private void publishAndroid(BluetoothDevice device, int level) {
        try {
            Class<?> service = Class.forName("com.android.bluetooth.btservice.AdapterService", false, loader);
            Method getter = service.getDeclaredMethod("getAdapterService");
            getter.setAccessible(true);
            Object instance = getter.invoke(null);
            if (instance == null) return;
            Method setter = service.getDeclaredMethod("setBatteryLevel", BluetoothDevice.class, int.class, boolean.class);
            setter.setAccessible(true);
            setter.invoke(instance, device, level, false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
    }
}
