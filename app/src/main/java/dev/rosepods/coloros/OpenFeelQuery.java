package dev.rosepods.coloros;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;

import java.util.UUID;
import java.util.function.Consumer;

/** One read-only RS Common request, and only if the expected headset service is present. */
@SuppressLint("MissingPermission") // The query runs only with the Bluetooth host's checked grant.
final class OpenFeelQuery extends BluetoothGattCallback {
    private static final UUID SERVICE = uuid("00fe");
    private static final UUID WRITE = uuid("00f1");
    private static final UUID NOTIFY = uuid("00f2");
    private static final UUID CCC = uuid("2902");

    private final Handler handler;
    private final Consumer<Battery> result;
    private final Runnable timeout = () -> finish(null);
    private final RoseProtocol.Decoder decoder = new RoseProtocol.Decoder(false);
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writer;
    private boolean complete;

    OpenFeelQuery(Handler handler, Consumer<Battery> result) {
        this.handler = handler;
        this.result = result;
    }

    void start(Context context, BluetoothDevice device) {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            finish(null);
            return;
        }
        try {
            gatt = device.connectGatt(context, false, this, BluetoothDevice.TRANSPORT_LE,
                    BluetoothDevice.PHY_LE_1M_MASK, handler);
            if (gatt == null) finish(null);
            else handler.postDelayed(timeout, 4200);
        } catch (RuntimeException e) {
            finish(null);
        }
    }

    @Override public void onConnectionStateChange(BluetoothGatt source, int status, int state) {
        if (complete || source != gatt) return;
        if (status != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) finish(null);
        else if (state == BluetoothProfile.STATE_CONNECTED) {
            try {
                if (!source.discoverServices()) finish(null);
            } catch (RuntimeException e) {
                finish(null);
            }
        }
    }

    @Override public void onServicesDiscovered(BluetoothGatt source, int status) {
        if (complete || source != gatt) return;
        if (status != BluetoothGatt.GATT_SUCCESS) {
            finish(null);
            return;
        }
        try {
            BluetoothGattService service = source.getService(SERVICE);
            writer = service == null ? null : service.getCharacteristic(WRITE);
            BluetoothGattCharacteristic reader = service == null ? null : service.getCharacteristic(NOTIFY);
            BluetoothGattDescriptor descriptor = reader == null ? null : reader.getDescriptor(CCC);
            if (writer == null || descriptor == null || !source.setCharacteristicNotification(reader, true)) {
                finish(null);
                return;
            }
            boolean notify = (reader.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0;
            boolean indicate = (reader.getProperties() & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0;
            if ((!notify && !indicate) || source.writeDescriptor(descriptor, notify
                    ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE) != BluetoothStatusCodes.SUCCESS) finish(null);
        } catch (RuntimeException e) {
            finish(null);
        }
    }

    @Override public void onDescriptorWrite(BluetoothGatt source, BluetoothGattDescriptor descriptor, int status) {
        if (complete || source != gatt || !CCC.equals(descriptor.getUuid())) return;
        try {
            int properties = writer.getProperties();
            int type = (properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                    ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
            if (status != BluetoothGatt.GATT_SUCCESS || source.writeCharacteristic(
                    writer, RoseProtocol.openFeelReadInfo(), type) != BluetoothStatusCodes.SUCCESS) finish(null);
        } catch (RuntimeException e) {
            finish(null);
        }
    }

    @Override public void onCharacteristicChanged(BluetoothGatt source, BluetoothGattCharacteristic characteristic, byte[] data) {
        if (complete || source != gatt || !NOTIFY.equals(characteristic.getUuid())) return;
        decoder.accept(data, frame -> {
            if (frame.type() != RoseProtocol.BATTERY) return;
            Battery battery = frame.battery(false);
            if (battery != null && battery.hasParts()) finish(battery);
        });
    }

    void cancel() { finish(null); }

    private void finish(Battery battery) {
        if (complete) return;
        complete = true;
        handler.removeCallbacks(timeout);
        if (gatt != null) {
            try {
                gatt.close();
            } catch (RuntimeException ignored) { }
            gatt = null;
        }
        result.accept(battery);
    }

    private static UUID uuid(String shortId) {
        return UUID.fromString("0000" + shortId + "-0000-1000-8000-00805f9b34fb");
    }
}
