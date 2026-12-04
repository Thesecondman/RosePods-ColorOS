// SPDX-License-Identifier: GPL-3.0-only
// Derived from HuaweiPods ColorOS by ByteJuno and contributors (ColorOsAccessoryPopupBridge.kt).
// Modified for RosePods ColorOS, 2026-12-04. See NOTICE for the upstream revision.
package dev.rosepods.coloros;

import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.os.Parcelable;
import android.os.PowerManager;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import dalvik.system.PathClassLoader;

/** PantaConnect renders the native card and owns its animation and complete button. */
final class NativePopup {
    static final long CONNECTED_UPDATE_MS = 120;
    private static final String DIALOG = "com.heytap.accessory.plugin.discovery.DialogParams";
    private static final String SCENE_SERVICE = "com.oplus.pantaconnect.pluginmgr.services.SceneService";
    private static final String SHOW_DIALOG = "com.heytap.accessory.plugin.discovery.action.DIALOG";

    private final Context context;
    private ClassLoader rendererLoader;

    NativePopup(Context context) { this.context = context; }

    boolean screenAllowsCard() {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager lock = context.getSystemService(KeyguardManager.class);
        return power != null && power.isInteractive() && lock != null && !lock.isKeyguardLocked();
    }

    boolean show(Headset model, Battery battery, boolean update) {
        if (!screenAllowsCard()) return false;
        try {
            if (rendererLoader == null) {
                ApplicationInfo info = context.getPackageManager().getApplicationInfo(RoseModule.ACCESSORY, 0);
                String path = info.sourceDir;
                if (info.splitSourceDirs != null) path += ":" + String.join(":", info.splitSourceDirs);
                rendererLoader = new PathClassLoader(path, context.getClassLoader());
            }
            Class<?> paramsType = Class.forName(DIALOG, true, rendererLoader);
            Object params = paramsType.getConstructor().newInstance();
            putText(paramsType, params, "setPackageName", RoseModule.ID);
            putText(paramsType, params, "setTitle", model.label);
            putText(paramsType, params, "setContinueButton", "完成");
            putText(paramsType, params, "setNotificationTile", model.label);
            putText(paramsType, params, "setNotificationContent", battery.display());
            paramsType.getMethod("setHideCancelButton", boolean.class).invoke(params, true);
            Class<?> imageType = Class.forName(DIALOG + "$DrawableDes", true, rendererLoader);
            Constructor<?> constructor = imageType.getConstructor(String.class, int.class, String.class);
            Object image = constructor.newInstance(battery.display(), model.imageId, "");
            paramsType.getMethod("addDrawableDes", imageType).invoke(params, image);

            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) return false;
            // This placeholder identifies the presentation only. The actual earbud address
            // stays in the Bluetooth session that supplies data and handles controls.
            Intent intent = new Intent(SHOW_DIALOG)
                    .setComponent(new ComponentName(RoseModule.ACCESSORY, SCENE_SERVICE))
                    .putExtra("dialog_type", update ? 2 : 0)
                    .putExtra("sdk_version", 3)
                    .putExtra("bluetooth_device", adapter.getRemoteDevice("02:00:00:00:00:00"))
                    .putExtra("dialog_params", (Parcelable) params);
            return context.startService(intent) != null;
        } catch (PackageManager.NameNotFoundException | ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(RoseModule.TAG, "Native card unavailable for " + model.label, e);
            return false;
        }
    }

    private static void putText(Class<?> type, Object params, String setter, String value)
            throws ReflectiveOperationException {
        type.getMethod(setter, String.class).invoke(params, value);
    }

    static void installArtwork(RoseModule module) throws ReflectiveOperationException {
        hookDrawable(module, Resources.class.getDeclaredMethod("getDrawable", int.class));
        hookDrawable(module, Resources.class.getDeclaredMethod("getDrawable", int.class, Resources.Theme.class));
    }

    private static void hookDrawable(RoseModule module, Method method) {
        module.hook(method).intercept(chain -> {
            int id = (int) chain.getArg(0);
            boolean openFeel = id == Headset.OPENFEEL.imageId || id == Headset.OPENFEEL.previousImageId;
            boolean ceramics = id == Headset.CERAMICS_U.imageId || id == Headset.CERAMICS_U.previousImageId;
            if ((openFeel || ceramics) && isQuickConnectCardLookup()) {
                return new BitmapDrawable((Resources) chain.getThisObject(), artwork(openFeel));
            }
            return chain.proceed();
        });
    }

    private static boolean isQuickConnectCardLookup() {
        for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
            String owner = frame.getClassName();
            if (owner.startsWith("com.oplus.pantaconnect.appcore.devicediscovery.") || owner.equals("td.v")) return true;
        }
        return false;
    }

    private static Bitmap artwork(boolean openFeel) {
        Bitmap bitmap = Bitmap.createBitmap(432, 288, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        int body = openFeel ? 0xffddd7ce : 0xff777d86;
        int front = openFeel ? 0xffece6dd : 0xffb4b9c1;
        paint.setColor(body);
        canvas.drawRoundRect(new RectF(87, 95, 345, 243), 66, 66, paint);
        paint.setColor(front);
        canvas.drawRoundRect(new RectF(87, 129, 345, 246), 52, 52, paint);
        for (int x : new int[] {147, 251}) {
            paint.setColor(body);
            if (openFeel) {
                paint.setStrokeWidth(13);
                paint.setStyle(Paint.Style.STROKE);
                canvas.drawArc(new RectF(x - 3, 43, x + 47, 94), 200, 280, false, paint);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawOval(new RectF(x - 11, 49, x + 16, 81), paint);
                canvas.drawOval(new RectF(x + 27, 72, x + 57, 100), paint);
            } else {
                canvas.drawOval(new RectF(x - 15, 44, x + 39, 84), paint);
                canvas.drawRoundRect(new RectF(x + 14, 63, x + 37, 114), 11, 11, paint);
            }
        }
        paint.setColor(Color.rgb(94, 153, 114));
        canvas.drawCircle(216, 210, 4, paint);
        return bitmap;
    }
}
