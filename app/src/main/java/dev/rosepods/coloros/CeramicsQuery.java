package dev.rosepods.coloros;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;
import java.util.function.Consumer;

/** A single bounded RFCOMM exchange. Closing the socket also unblocks read/connect. */
final class CeramicsQuery implements Runnable {
    static final int READ_MODE = 0;
    private static final UUID SERVICE = UUID.fromString("0cf12d31-fac3-4553-bd80-d6832e7b3931");

    record Result(Battery battery, int mode, boolean success) {}

    private final BluetoothSocket socket;
    private final int request;
    private final Handler handler;
    private final Consumer<Result> callback;
    private final Runnable timeout = () -> finish(false);
    private volatile Battery battery;
    private volatile int mode = -1;
    private volatile boolean complete;

    CeramicsQuery(BluetoothDevice device, int request, Handler handler, Consumer<Result> callback) throws IOException {
        this.socket = device.createInsecureRfcommSocketToServiceRecord(SERVICE);
        this.request = request;
        this.handler = handler;
        this.callback = callback;
    }

    void start() {
        handler.postDelayed(timeout, 4500);
        new Thread(this, "RosePods-RFCOMM").start();
    }

    @Override public void run() {
        boolean success = false;
        try {
            socket.connect();
            if (!complete) {
                InputStream input = socket.getInputStream();
                SystemClock.sleep(300);
                if (!complete) success = exchange(input, socket.getOutputStream());
            }
        } catch (IOException | RuntimeException ignored) {
            // Disconnect and timeout close the same socket as the normal completion path.
        }
        boolean outcome = success;
        handler.post(() -> finish(outcome));
    }

    private boolean exchange(InputStream input, OutputStream output) throws IOException {
        RoseProtocol.Decoder decoder = new RoseProtocol.Decoder(true);
        if (RoseProtocol.isRequestedMode(request)) {
            send(output, 0, RoseProtocol.MODE, request);
            // Give the earbud time to apply the write before asking for its final state.
            SystemClock.sleep(180);
            if (complete) return false;
            send(output, 1, 0xfa, RoseProtocol.MODE);
            boolean acknowledged = false;
            while (!complete) {
                RoseProtocol.Frame frame = decoder.read(input);
                RoseProtocol.Frame ack = frame.field(RoseProtocol.ACK);
                if (frame.sequence() == 0 && ack != null) {
                    if (ack.value() > 0) return false;
                    acknowledged = ack.value() == 0;
                }
                RoseProtocol.Frame reported = frame.field(RoseProtocol.MODE);
                if (reported != null && validReportedMode(reported.value())) {
                    mode = reported.value();
                    if (mode == request && (acknowledged || frame.sequence() == 1)) return true;
                }
            }
            return false;
        }

        send(output, 0, 0xfa, RoseProtocol.MODE);
        SystemClock.sleep(180);
        if (complete) return false;
        send(output, 1, 0xfa, RoseProtocol.BATTERY);
        while (!complete) {
            RoseProtocol.Frame frame = decoder.read(input);
            RoseProtocol.Frame charge = frame.field(RoseProtocol.BATTERY);
            if (charge != null) battery = charge.battery(true);
            RoseProtocol.Frame reported = frame.field(RoseProtocol.MODE);
            if (reported != null && validReportedMode(reported.value())) {
                mode = reported.value();
            }
            if (battery != null && mode >= 0) return true;
        }
        return false;
    }

    private static boolean validReportedMode(int mode) { return mode >= 1 && mode <= 7; }

    private static void send(OutputStream output, int sequence, int first, int second) throws IOException {
        output.write(RoseProtocol.v2Command(sequence, first, second));
        output.flush();
    }

    void cancel() { finish(false); }

    private void finish(boolean success) {
        if (complete) return;
        complete = true;
        handler.removeCallbacks(timeout);
        try {
            socket.close();
        } catch (IOException | RuntimeException ignored) { }
        boolean confirmed = success || (request == READ_MODE && mode >= 0);
        if (confirmed) Log.i(RoseModule.TAG, "CERAMICS-U mode request=" + request + " confirmed=" + mode);
        callback.accept(new Result(battery, mode, confirmed));
    }
}
