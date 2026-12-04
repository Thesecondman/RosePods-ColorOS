package dev.rosepods.coloros;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.util.Log;

import java.util.List;
import java.util.function.BiConsumer;

/** Publishes a single notification from the already running Bluetooth host. */
final class HeadsetNotification {
    private static final String CHANNEL = "rosepods_connected_headsets";
    private static final String TAG = "RosePods";
    private static final int ID = 0x526f;
    private static final String CHANGE_MODE = RoseModule.ID + ".NOTIFICATION_MODE";
    private static final String SCHEME = "rosepods-anc";

    record State(Headset model, Battery battery, int mode, int pendingMode, boolean readingMode,
                 boolean modeFailed, String token) {
        String summary() { return model.label + " · " + battery.display(); }
    }

    private final Context context;
    private final NotificationManager manager;
    private final BiConsumer<String, Integer> changeMode;
    private List<State> visible = List.of();
    private boolean receiverRegistered;
    private boolean channelCreated;

    HeadsetNotification(Context context, BiConsumer<String, Integer> changeMode) {
        this.context = context;
        this.manager = context.getSystemService(NotificationManager.class);
        this.changeMode = changeMode;
    }

    void clear() {
        if (manager == null) return;
        try {
            manager.cancel(TAG, ID);
        } catch (RuntimeException e) {
            Log.w(RoseModule.TAG, "Unable to clear headset notification", e);
        }
        visible = List.of();
        try {
            if (receiverRegistered) {
                context.unregisterReceiver(receiver);
                receiverRegistered = false;
            }
        } catch (RuntimeException e) {
            Log.w(RoseModule.TAG, "Unable to unregister headset notification action", e);
        }
    }

    // Notification posting is performed with the checked Bluetooth host grant.
    @SuppressLint({"MissingPermission", "NotificationPermission"})
    void show(List<State> states) {
        if (manager == null) return;
        if (states.isEmpty()) {
            if (!visible.isEmpty() || receiverRegistered) clear();
            return;
        }
        if (visible.equals(states)) return;
        try {
            if (!manager.areNotificationsEnabled()
                    || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                clear();
                return;
            }
            if (!channelCreated) {
                NotificationChannel channel = new NotificationChannel(CHANNEL, "RosePods 耳机", NotificationManager.IMPORTANCE_LOW);
                channel.setShowBadge(false);
                manager.createNotificationChannel(channel);
                channelCreated = true;
            }
            State ceramics = states.stream().filter(state -> state.model() == Headset.CERAMICS_U).findFirst().orElse(null);
            if (ceramics != null && !receiverRegistered) {
                IntentFilter filter = new IntentFilter(CHANGE_MODE);
                filter.addDataScheme(SCHEME);
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
                receiverRegistered = true;
            } else if (ceramics == null && receiverRegistered) {
                context.unregisterReceiver(receiver);
                receiverRegistered = false;
            }

            State first = states.get(0);
            Notification.Builder notice = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_headset)
                    .setContentTitle(states.size() == 1 ? first.model().label : "RosePods 耳机")
                    .setContentText(states.size() == 1 ? first.battery().display() : first.summary())
                    .setShowWhen(false)
                    .setOnlyAlertOnce(true)
                    .setOngoing(true);
            Notification.InboxStyle details = new Notification.InboxStyle();
            for (State state : states) details.addLine(states.size() == 1 ? state.battery().display() : state.summary());
            if (ceramics != null) {
                int pending = ceramics.pendingMode();
                if (pending > 0) {
                    details.addLine("正在切换至" + RoseProtocol.modeLabel(pending));
                } else if (ceramics.readingMode()) {
                    details.addLine("正在读取降噪模式");
                } else {
                    if (ceramics.modeFailed()) details.addLine("耳机未确认操作");
                    int[] alternatives = RoseProtocol.alternativeModes(ceramics.mode());
                    if (alternatives.length == 0) {
                        notice.addAction(new Notification.Action.Builder(null, "切到降噪",
                                modeIntent(ceramics.token(), RoseProtocol.ANC)).build());
                    }
                    for (int mode : alternatives) {
                        notice.addAction(new Notification.Action.Builder(null, RoseProtocol.modeLabel(mode),
                                modeIntent(ceramics.token(), mode)).build());
                    }
                }
            }
            manager.notify(TAG, ID, notice.setStyle(details).build());
            visible = List.copyOf(states);
        } catch (RuntimeException e) {
            Log.w(RoseModule.TAG, "Unable to show headset notification", e);
        }
    }

    private PendingIntent modeIntent(String token, int mode) {
        Uri data = new Uri.Builder().scheme(SCHEME).authority("mode")
                .appendPath(token).appendPath(Integer.toString(mode)).build();
        Intent intent = new Intent(CHANGE_MODE).setPackage(RoseModule.BLUETOOTH).setData(data);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE);
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context receiverContext, Intent intent) {
            Uri data = intent.getData();
            if (!CHANGE_MODE.equals(intent.getAction()) || data == null || !"mode".equals(data.getAuthority())) return;
            List<String> segments = data.getPathSegments();
            if (segments.size() != 2) return;
            String mode = segments.get(1);
            if (mode.length() == 1 && mode.charAt(0) >= '1' && mode.charAt(0) <= '4') {
                changeMode.accept(segments.get(0), mode.charAt(0) - '0');
            }
        }
    };
}
