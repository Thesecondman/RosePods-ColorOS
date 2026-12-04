package dev.rosepods.coloros;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Adds the CERAMICS-U ANC entry to the ColorOS wireless device detail fragment. */
final class WirelessDevicePanel {
    private static final String FRAGMENT = "C2.X";
    private static final String SETTINGS_FRAGMENT = "com.android.settings.SettingsPreferenceFragment";
    private static final String PREFERENCE = "androidx.preference.Preference";
    private static final String DEVICE_FIELD = "f228u";
    private static final String DEVICE_ARGUMENT = "device";
    private static final String KEY = RoseModule.ID + ".anc";
    private static final String TITLE = "降噪模式";

    private final RoseModule module;
    private final ClassLoader loader;

    WirelessDevicePanel(RoseModule module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    void install() {
        try {
            Class<?> fragmentClass = Class.forName(FRAGMENT, false, loader);
            if (!isSettingsFragment(fragmentClass)) {
                Log.w(RoseModule.TAG, "Wireless detail fragment is not a SettingsPreferenceFragment");
                return;
            }
            Method entry = findMethod(fragmentClass, "onCreate", Bundle.class);
            module.hook(entry).intercept(chain -> {
                Object result = chain.proceed();
                Object fragment = chain.getThisObject();
                if (fragmentClass.isInstance(fragment)) {
                    try {
                        afterCreate(fragment, chain.getArg(0) instanceof Bundle saved ? saved : null);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        Log.w(RoseModule.TAG, "Wireless detail ANC row not recognized", e);
                    }
                }
                return result;
            });
            module.log(Log.INFO, RoseModule.TAG, "Wireless detail ANC hook ready in " + FRAGMENT);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(RoseModule.TAG, "Wireless detail class " + FRAGMENT + " was not found", e);
        }
    }

    private static boolean isSettingsFragment(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (SETTINGS_FRAGMENT.equals(current.getName())) return true;
        }
        return false;
    }

    // Bluetooth calls use the wireless settings host's own grant.
    @SuppressLint("MissingPermission")
    private void afterCreate(Object fragment, Bundle saved) throws ReflectiveOperationException {
        Context context = (Context) findMethod(fragment.getClass(), "getContext").invoke(fragment);
        if (context == null) return;
        BluetoothDevice device = resolveDevice(fragment, saved);
        if (device == null) return;
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                || device.getBondState() != BluetoothDevice.BOND_BONDED
                || Headset.fromName(device.getName()) != Headset.CERAMICS_U) return;

        Method find = findMethod(fragment.getClass(), "findPreference", CharSequence.class);
        if (find.invoke(fragment, KEY) != null) return;
        Object screen = findMethod(fragment.getClass(), "getPreferenceScreen").invoke(fragment);
        if (screen == null) return;

        Object preference = preference(context, device.getAddress());
        findSingleArgument(screen.getClass(), "addPreference", preference.getClass()).invoke(screen, preference);
        module.log(Log.INFO, RoseModule.TAG, "Added CERAMICS-U ANC preference");
    }

    private Object preference(Context context, String address) throws ReflectiveOperationException {
        Class<?> preferenceClass = Class.forName(PREFERENCE, false, loader);
        Constructor<?> constructor = preferenceClass.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        Object preference = constructor.newInstance(context);

        findMethod(preferenceClass, "setTitle", CharSequence.class).invoke(preference, TITLE);
        findMethod(preferenceClass, "setSummary", CharSequence.class).invoke(preference, Headset.CERAMICS_U.label);
        findMethod(preferenceClass, "setKey", String.class).invoke(preference, KEY);
        findMethod(preferenceClass, "setOrder", int.class).invoke(preference, 1000);

        Method setter = findMethod(preferenceClass, "setOnPreferenceClickListener", 1);
        Class<?> listenerType = setter.getParameterTypes()[0];
        Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{listenerType}, (proxy, method, arguments) -> {
            String name = method.getName();
            if ("equals".equals(name)) return proxy == arguments[0];
            if ("hashCode".equals(name)) return System.identityHashCode(proxy);
            if ("toString".equals(name)) return "RoseAncPreference";
            Class<?> result = method.getReturnType();
            if (result == boolean.class || result == Boolean.class) {
                showDialog(context, address);
                return true;
            }
            return null;
        });
        setter.invoke(preference, listener);
        return preference;
    }

    private void showDialog(Context context, String address) {
        CeramicsControls controls = new CeramicsControls(context, address);
        new AlertDialog.Builder(context)
                .setTitle(TITLE)
                .setView(controls)
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static BluetoothDevice resolveDevice(Object fragment, Bundle saved) throws ReflectiveOperationException {
        Object arguments = findMethod(fragment.getClass(), "getArguments").invoke(fragment);
        BluetoothDevice device = deviceFrom(arguments);
        if (device != null) return device;
        device = deviceFrom(saved);
        if (device != null) return device;
        Field field = findField(fragment.getClass(), DEVICE_FIELD);
        if (field != null && field.getType() == BluetoothDevice.class) {
            field.setAccessible(true);
            if (field.get(fragment) instanceof BluetoothDevice value) return value;
        }
        return null;
    }

    private static BluetoothDevice deviceFrom(Object bundle) {
        if (!(bundle instanceof Bundle args)) return null;
        return args.getParcelable(DEVICE_ARGUMENT, BluetoothDevice.class);
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... arguments) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Method method = current.getDeclaredMethod(name, arguments);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) { }
        }
        throw new NoSuchMethodException(name);
    }

    private static Method findMethod(Class<?> type, String name, int arity) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == arity) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Method findSingleArgument(Class<?> type, String name, Class<?> argument) throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterCount() != 1) continue;
                if (method.getParameterTypes()[0].isAssignableFrom(argument)) {
                    method.setAccessible(true);
                    return method;
                }
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) { }
        }
        return null;
    }
}
