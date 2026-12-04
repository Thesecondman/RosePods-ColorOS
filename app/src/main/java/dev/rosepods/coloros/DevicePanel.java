// SPDX-License-Identifier: GPL-3.0-only
// Derived from HuaweiPods ColorOS by ByteJuno and contributors (ColorOsMyDevicesHook.kt).
// Modified for RosePods ColorOS, 2026-12-04. See NOTICE for the upstream revision.
package dev.rosepods.coloros;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Adapts the ColorOS 16 legacy detail and the ColorOS 17 preference detail. */
final class DevicePanel {
    private static final String LEGACY = "com.oplus.mydevices.bluetooth.fragment.BtDetailPageFragment";
    private static final String MODERN = "com.heytap.mydevices.plugin.bluetooth.fragment.BtDetailPageFragment";
    private static final String PREFERENCE = "androidx.preference.Preference";
    private static final String ROW_TAG = RoseModule.ID + ".controls";
    private static final String SETTINGS_KEY = "pref_bt_audio_settings";

    private final RoseModule module;
    private final ClassLoader loader;
    private final Map<Object, String> preferences = new WeakHashMap<>();
    private final Set<Method> bindings = new HashSet<>();

    DevicePanel(RoseModule module, ClassLoader loader) {
        this.module = module;
        this.loader = loader;
    }

    void install() {
        boolean legacy = hookDetail(LEGACY, false);
        boolean modern = hookDetail(MODERN, true);
        if (!legacy && !modern) Log.w(RoseModule.TAG, "Known My Devices detail classes were not found");
        else module.log(Log.INFO, RoseModule.TAG, "Device detail hooks ready, legacy=" + legacy + ", preference=" + modern);
    }

    private boolean hookDetail(String name, boolean modern) {
        try {
            Class<?> fragmentClass = Class.forName(name, false, loader);
            Method entry = findMethod(fragmentClass, "onViewCreated", View.class, Bundle.class);
            module.hook(entry).intercept(chain -> {
                Object result = chain.proceed();
                Object fragment = chain.getThisObject();
                if (fragmentClass.isInstance(fragment) && chain.getArg(0) instanceof View root) {
                    try {
                        attach(fragment, root, modern);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        Log.w(RoseModule.TAG, "My Devices detail layout not recognized", e);
                    }
                }
                return result;
            });
            if (modern) hookPreferenceBindings(Class.forName(PREFERENCE, false, loader));
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    // The injected view uses the device-space host's Bluetooth grant.
    @SuppressLint("MissingPermission")
    private void attach(Object fragment, View root, boolean modern) throws ReflectiveOperationException {
        String address = fragmentAddress(fragment);
        if (address == null) return;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) return;
        BluetoothDevice device = adapter.getRemoteDevice(address);
        if (root.getContext().checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                || device.getBondState() != BluetoothDevice.BOND_BONDED
                || Headset.fromName(device.getName()) != Headset.CERAMICS_U) return;

        if (!modern) {
            int rowId = root.getResources().getIdentifier("row_bt_setting", "id", RoseModule.MY_DEVICES);
            View row = rowId == 0 ? null : root.findViewById(rowId);
            if (row == null) {
                Object binding = fieldValue(fragment, "_binding");
                if (binding != null && fieldValue(binding, "h") instanceof LinearLayout bindingRow) row = bindingRow;
            }
            if (row == null) Log.w(RoseModule.TAG, "CERAMICS-U detail is missing the Bluetooth settings row");
            else attachControls(row, address, true);
            return;
        }
        Method find = findMethod(fragment.getClass(), "findPreference", CharSequence.class);
        Object preference = find.invoke(fragment, SETTINGS_KEY);
        if (preference != null) {
            preferences.put(preference, address);
            hookPreferenceBindings(preference.getClass());
        }
    }

    private void hookPreferenceBindings(Class<?> type) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (Method method : current.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.getReturnType() != void.class
                        || method.getParameterCount() != 1) continue;
                Class<?> holder = method.getParameterTypes()[0];
                Field itemView = findField(holder, "itemView");
                if (itemView == null || !View.class.isAssignableFrom(itemView.getType()) || !bindings.add(method)) continue;
                itemView.setAccessible(true);
                module.hook(method).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object bound = chain.getArg(0);
                        if (bound != null && itemView.get(bound) instanceof View row) {
                            attachControls(row, preferences.get(chain.getThisObject()), false);
                        }
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        Log.w(RoseModule.TAG, "Unable to bind CERAMICS-U controls", e);
                    }
                    return result;
                });
            }
            if (PREFERENCE.equals(current.getName())) break;
        }
    }

    private static void attachControls(View row, String address, boolean legacy) {
        if (row == null) return;
        CeramicsControls old = row.findViewWithTag(ROW_TAG);
        if (old != null) {
            if (old.address.equals(address)) return;
            if (old.getParent() instanceof ViewGroup parent) parent.removeView(old);
        }
        if (address == null) return;

        TextView summary = row.findViewById(android.R.id.summary);
        if (summary == null && legacy) summary = secondText(row, new int[1]);
        if (summary == null) return;
        if (summary.getParent() instanceof LinearLayout column && column.getOrientation() == LinearLayout.VERTICAL) {
            CeramicsControls controls = new CeramicsControls(row.getContext(), address);
            controls.setTag(ROW_TAG);
            column.addView(controls);
            Log.i(RoseModule.TAG, "Attached CERAMICS-U controls");
        } else if (summary.getId() == android.R.id.summary && summary.getParent() instanceof RelativeLayout group) {
            View title = group.findViewById(android.R.id.title);
            if (title == null || title.getParent() != group) return;
            CeramicsControls controls = new CeramicsControls(row.getContext(), address);
            controls.setTag(ROW_TAG);
            RelativeLayout.LayoutParams params = new RelativeLayout.LayoutParams(-1, -2);
            params.addRule(RelativeLayout.BELOW, summary.getId());
            params.addRule(RelativeLayout.ALIGN_PARENT_START);
            params.addRule(RelativeLayout.ALIGN_PARENT_END);
            group.addView(controls, params);
            Log.i(RoseModule.TAG, "Attached CERAMICS-U controls");
        }
    }

    private static Object fieldValue(Object instance, String name) throws IllegalAccessException {
        Field field = findField(instance.getClass(), name);
        if (field == null) return null;
        field.setAccessible(true);
        return field.get(instance);
    }

    private static TextView secondText(View root, int[] visited) {
        if (root instanceof TextView text && ++visited[0] == 2) return text;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = secondText(group.getChildAt(i), visited);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String fragmentAddress(Object fragment) throws IllegalAccessException {
        Field mac = findField(fragment.getClass(), "mMac");
        if (mac != null) {
            mac.setAccessible(true);
            if (mac.get(fragment) instanceof String value && BluetoothAdapter.checkBluetoothAddress(value)) return value;
        }
        String address = null;
        for (Class<?> type = fragment.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (field.getType() != String.class || Modifier.isStatic(field.getModifiers())) continue;
                field.setAccessible(true);
                if (field.get(fragment) instanceof String value && BluetoothAdapter.checkBluetoothAddress(value)) {
                    if (address != null && !address.equals(value)) return null;
                    address = value;
                }
            }
        }
        return address;
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) { }
        }
        return null;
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
}
