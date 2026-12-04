package dev.rosepods.coloros;

import android.app.BroadcastOptions;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.ResultReceiver;

final class PanelCommand {
    static final String ACTION = RoseModule.ID + ".PANEL";
    static final String ADDRESS = "address";
    static final String TOKEN = "token";
    static final String REQUEST = "request";
    static final String RECEIVER = "receiver";
    static final int OPEN = 0;
    static final int CLOSE = -1;
    static final int OK = 0;
    static final int FAILED = 1;
    static final int DISCONNECTED = 2;

    private PanelCommand() {}

    static void send(Context context, String address, String token, int request, ResultReceiver callback) {
        Intent intent = new Intent(ACTION).setPackage(RoseModule.BLUETOOTH)
                .putExtra(ADDRESS, address).putExtra(TOKEN, token).putExtra(REQUEST, request);
        if (callback != null) intent.putExtra(RECEIVER, callback);
        context.sendBroadcast(intent, null, BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    static boolean trusted(Context context, BroadcastReceiver receiver) {
        String sender = receiver.getSentFromPackage();
        if (!RoseModule.MY_DEVICES.equals(sender) && !RoseModule.WIRELESS_SETTINGS.equals(sender)) return false;
        try {
            return receiver.getSentFromUid() == context.getPackageManager().getPackageUid(sender, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static void reply(ResultReceiver callback, int status, int mode, Battery battery) {
        if (callback == null) return;
        Bundle result = new Bundle();
        result.putInt("mode", mode);
        result.putString("battery", battery.hasParts() || battery.overall() >= 0 ? battery.display() : "电量未知");
        callback.send(status, result);
    }
}
