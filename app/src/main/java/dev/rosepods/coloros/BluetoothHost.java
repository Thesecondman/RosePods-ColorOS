package dev.rosepods.coloros;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHeadset;
import android.bluetooth.BluetoothLeAudio;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** One session per connected device, mutated on the Bluetooth process main looper. */
final class BluetoothHost {
    private static final long CARD_UPDATE_WINDOW_MS = 7000;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final NativePopup popup;
    private final PlatformBattery systemBattery;
    private final HeadsetNotification notification;
    private final Map<String, Link> links = new HashMap<>();
    private Link card;
    private boolean sessionEventsRegistered;

    BluetoothHost(Context context) {
        this.context = context;
        popup = new NativePopup(context);
        systemBattery = new PlatformBattery(context);
        notification = new HeadsetNotification(context, this::changeModeFromNotification);
    }

    void listen() {
        IntentFilter filter = new IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        context.registerReceiver(profileEvents, filter, Context.RECEIVER_EXPORTED);
        notification.clear();
        Log.i(RoseModule.TAG, "Bluetooth connection listener ready");
    }

    private final BroadcastReceiver profileEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context receiverContext, Intent intent) {
            try {
                onBluetoothEvent(intent);
            } catch (RuntimeException | LinkageError e) {
                Log.w(RoseModule.TAG, "Unable to process Bluetooth event", e);
            }
        }
    };

    // Bluetooth calls run under the host app's grants, not this APK's manifest.
    @SuppressLint("MissingPermission")
    private void onBluetoothEvent(Intent intent) {
        String action = intent.getAction();
        if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                for (Link link : new ArrayList<>(links.values())) disconnect(link);
            }
            return;
        }

        BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        if (device == null) return;
        Link link = links.get(device.getAddress());
        int state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1);
        if (state == BluetoothProfile.STATE_CONNECTED) {
            if (link != null) {
                link.profiles.add(action);
                return;
            }
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
                    || device.getBondState() != BluetoothDevice.BOND_BONDED) return;
            Headset model = Headset.fromName(device.getName());
            if (model != null) connect(device, model, action);
        } else if (state == BluetoothProfile.STATE_DISCONNECTED && link != null) {
            link.profiles.remove(action);
            if (link.profiles.isEmpty()) disconnect(link);
        }
    }

    private void connect(BluetoothDevice device, Headset model, String profile) {
        Link link = new Link(device, model, Battery.UNKNOWN.withOverall(PlatformBattery.currentLevel(device)));
        link.profiles.add(profile);
        links.put(device.getAddress(), link);
        updateSessionListener();
        Log.i(RoseModule.TAG, "Connected " + model.label);
        if (popup.show(model, link.battery, false)) {
            if (card != null && card.markConnected != null) main.removeCallbacks(card.markConnected);
            card = link;
            link.cardOpenedAt = SystemClock.elapsedRealtime();
            link.markConnected = () -> {
                link.markConnected = null;
                refreshCard(link);
            };
            main.postDelayed(link.markConnected, NativePopup.CONNECTED_UPDATE_MS);
        }

        if (model == Headset.OPENFEEL) {
            link.openFeel = new OpenFeelQuery(main, battery -> {
                link.openFeel = null;
                if (isCurrent(link) && battery != null) recordBattery(link, battery);
            });
            link.openFeel.start(context, device);
        } else {
            startCeramics(link, CeramicsQuery.READ_MODE, true);
        }
        updateNotification();
    }

    private void disconnect(Link link) {
        links.remove(link.device.getAddress());
        if (card == link) card = null;
        if (link.markConnected != null) main.removeCallbacks(link.markConnected);
        if (link.openFeel != null) link.openFeel.cancel();
        if (link.query != null) link.query.cancel();
        if (link.battery.hasParts()) systemBattery.clear(link.device);
        PanelCommand.reply(link.panel, PanelCommand.DISCONNECTED, -1, Battery.UNKNOWN);
        link.panel = null;
        updateSessionListener();
        updateNotification();
        Log.i(RoseModule.TAG, "Disconnected " + link.model.label + " and released session");
    }

    private boolean isCurrent(Link link) { return links.get(link.device.getAddress()) == link; }

    private void refreshCard(Link link) {
        if (card != link || link.markConnected != null) return;
        if (SystemClock.elapsedRealtime() - link.cardOpenedAt <= CARD_UPDATE_WINDOW_MS) {
            popup.show(link.model, link.battery, true);
        } else {
            card = null;
        }
    }

    private void recordBattery(Link link, Battery fresh) {
        Battery updated = fresh.withOverall(link.battery.overall());
        if (updated.equals(link.battery)) return;
        link.battery = updated;
        systemBattery.publish(link.device, updated);
        refreshCard(link);
        updateNotification();
    }

    private void updateSessionListener() {
        boolean connected = !links.isEmpty();
        if (connected == sessionEventsRegistered) return;
        if (connected) {
            IntentFilter filter = new IntentFilter(PlatformBattery.ACTION_LEVEL);
            filter.addAction(PanelCommand.ACTION);
            context.registerReceiver(sessionEvents, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.unregisterReceiver(sessionEvents);
        }
        sessionEventsRegistered = connected;
    }

    private final BroadcastReceiver sessionEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context receiverContext, Intent intent) {
            try {
                if (PlatformBattery.ACTION_LEVEL.equals(intent.getAction())) onBatteryLevel(intent);
                else if (PanelCommand.trusted(receiverContext, this)) onPanelCommand(intent);
            } catch (RuntimeException e) {
                Log.w(RoseModule.TAG, "Unable to process session event", e);
            }
        }
    };

    private void onBatteryLevel(Intent intent) {
        BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        if (device == null) return;
        Link link = links.get(device.getAddress());
        int level = intent.getIntExtra(PlatformBattery.EXTRA_LEVEL, -1);
        if (link != null && level >= 0 && level <= 100 && level != link.battery.overall()) {
            link.battery = link.battery.withOverall(level);
            refreshCard(link);
            updateNotification();
        }
    }

    private void onPanelCommand(Intent intent) {
        Link link = links.get(intent.getStringExtra(PanelCommand.ADDRESS));
        String token = intent.getStringExtra(PanelCommand.TOKEN);
        int request = intent.getIntExtra(PanelCommand.REQUEST, Integer.MIN_VALUE);
        ResultReceiver reply = intent.getParcelableExtra(PanelCommand.RECEIVER, ResultReceiver.class);
        if (link == null || link.model != Headset.CERAMICS_U || token == null) {
            PanelCommand.reply(reply, PanelCommand.DISCONNECTED, -1, Battery.UNKNOWN);
            return;
        }
        if (request == PanelCommand.OPEN && reply != null) {
            if (link.panel != null && !token.equals(link.panelToken)) {
                PanelCommand.reply(link.panel, PanelCommand.DISCONNECTED, -1, Battery.UNKNOWN);
                cancelPanelQuery(link);
            }
            link.panelToken = token;
            link.panel = reply;
            if (link.query == null) startCeramics(link, CeramicsQuery.READ_MODE);
            return;
        }
        if (!token.equals(link.panelToken)) return;
        if (request == PanelCommand.CLOSE) {
            link.panelToken = null;
            link.panel = null;
            cancelPanelQuery(link);
        } else if (RoseProtocol.isRequestedMode(request) && link.query == null) {
            startCeramics(link, request);
        }
    }

    private void startCeramics(Link link, int request) {
        startCeramics(link, request, false);
    }

    private void startCeramics(Link link, int request, boolean keepOnPanelClose) {
        int generation = ++link.queryGeneration;
        link.request = request;
        link.sharedQuery = keepOnPanelClose;
        link.modeFailed = false;
        try {
            link.query = new CeramicsQuery(link.device, request, main, result -> {
                if (!isCurrent(link) || generation != link.queryGeneration) return;
                completeCeramics(link, request, keepOnPanelClose, result);
            });
            link.query.start();
            updateNotification();
        } catch (IOException | RuntimeException e) {
            completeCeramics(link, request, keepOnPanelClose, new CeramicsQuery.Result(null, -1, false));
        }
    }

    private void completeCeramics(Link link, int request, boolean keepOnPanelClose, CeramicsQuery.Result result) {
        link.query = null;
        link.sharedQuery = false;
        link.modeFailed = !result.success();
        if (result.mode() >= 0) link.mode = result.mode();
        boolean useFallback = keepOnPanelClose && request == CeramicsQuery.READ_MODE && link.mode < 0;
        if (useFallback) {
            Log.i(RoseModule.TAG, "CERAMICS-U initial mode unknown; trying ANC once");
            startCeramics(link, RoseProtocol.ANC, true);
        }
        if (result.battery() != null) recordBattery(link, result.battery());
        if (useFallback) return;
        updateNotification();
        PanelCommand.reply(link.panel, result.success() ? PanelCommand.OK : PanelCommand.FAILED,
                link.mode, link.battery);
    }

    private void cancelPanelQuery(Link link) {
        if (link.query == null || link.sharedQuery) return;
        link.queryGeneration++;
        CeramicsQuery query = link.query;
        link.query = null;
        query.cancel();
        updateNotification();
    }

    private void changeModeFromNotification(String token, int request) {
        for (Link link : links.values()) {
            if (link.model == Headset.CERAMICS_U && token.equals(link.notificationToken) && link.query == null) {
                if (request != link.mode) startCeramics(link, request, true);
                return;
            }
        }
    }

    private void updateNotification() {
        notification.show(links.values().stream()
                .sorted((first, second) -> first.model.compareTo(second.model))
                .map(link -> new HeadsetNotification.State(link.model, link.battery, link.mode,
                        link.query != null && RoseProtocol.isRequestedMode(link.request) ? link.request : 0,
                        link.query != null && link.request == CeramicsQuery.READ_MODE,
                        link.modeFailed, link.notificationToken))
                .toList());
    }

    private static final class Link {
        final BluetoothDevice device;
        final Headset model;
        final Set<String> profiles = new HashSet<>();
        final String notificationToken = UUID.randomUUID().toString();
        Battery battery;
        int mode = -1;
        long cardOpenedAt;
        Runnable markConnected;
        OpenFeelQuery openFeel;
        CeramicsQuery query;
        int queryGeneration;
        int request;
        String panelToken;
        ResultReceiver panel;
        boolean sharedQuery;
        boolean modeFailed;

        Link(BluetoothDevice device, Headset model, Battery battery) {
            this.device = device;
            this.model = model;
            this.battery = battery;
        }
    }
}
