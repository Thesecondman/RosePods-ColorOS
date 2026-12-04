package dev.rosepods.coloros;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.function.Consumer;

/** RS Common (OpenFeel) and RS Common V2 (CERAMICS-U) on-wire formats. */
final class RoseProtocol {
    static final int MODE = 0x09;
    static final int BATTERY = 0x0c;
    static final int ACK = 0xfe;
    static final int ANC = 1;

    private RoseProtocol() {}

    static byte[] v2Command(int sequence, int first, int second) {
        byte[] frame = {(byte) 0xff, (byte) sequence, 2, (byte) first, (byte) second, 0, (byte) 0xaa};
        frame[5] = (byte) checksum(frame, 5);
        return frame;
    }

    static byte[] openFeelReadInfo() {
        return new byte[] {(byte) 0xff, 0, 15, (byte) 0xfa, 1, 7, 8, 9, 12, 13, 14, 18,
                0x2a, 0x2b, 0x2c, 0x2d, 0x2e, 0x33, (byte) 0xaa};
    }

    static boolean isRequestedMode(int mode) {
        return mode >= 1 && mode <= 4;
    }

    static int[] alternativeModes(int mode) {
        if (mode < 1 || mode > 7) return new int[0];
        int excluded = mode > 4 ? ANC : mode; // The remaining reported values are variants of ANC.
        int[] modes = new int[3];
        int index = 0;
        for (int choice = 1; choice <= 4; choice++) {
            if (choice != excluded) modes[index++] = choice;
        }
        return modes;
    }

    static String modeLabel(int mode) {
        return switch (mode) {
            case 1 -> "降噪";
            case 2 -> "普通";
            case 3 -> "通透";
            case 4 -> "抗风噪";
            case 5 -> "自适应降噪";
            case 6 -> "深度降噪";
            case 7 -> "动态降噪";
            default -> "未知";
        };
    }

    static Battery battery(byte[] body, boolean v2) {
        if (body.length < 3) return null;
        int left = part(body[0] & 0x7f);
        int right = part(body[1] & 0x7f);
        int box = part(body[2] & (v2 ? 0x7f : 0xff));
        // A zero box field is ambiguous in the available RS Common capture.
        if (!v2 && box == 0) box = -1;
        int charging = charging(body[0], left, 1) | charging(body[1], right, 2);
        if (v2) charging |= charging(body[2], box, 4);
        return new Battery(-1, left, right, box, charging);
    }

    private static int part(int level) {
        return level <= 100 ? level : -1;
    }

    private static int charging(byte raw, int level, int mask) {
        return level >= 0 && (raw & 0x80) != 0 ? mask : 0;
    }

    private static int checksum(byte[] frame, int end) {
        int sum = 0;
        for (int index = 0; index < end; index++) sum += frame[index] & 0xff;
        return sum & 0xff;
    }

    record Frame(int sequence, byte[] body) {
        int type() { return body[0] & 0xff; }
        int value() { return body.length > 1 ? body[1] & 0xff : -1; }
        Battery battery(boolean v2) { return RoseProtocol.battery(Arrays.copyOfRange(body, 1, body.length), v2); }

        Frame field(int wanted) {
            if (type() == wanted) return this;
            for (int offset = 0; offset + 1 < body.length;) {
                int length = body[offset] & 0xff;
                int end = offset + 1 + length;
                if (length == 0 || end > body.length) return null;
                if ((body[offset + 1] & 0xff) == wanted) {
                    return new Frame(sequence, Arrays.copyOfRange(body, offset + 1, end));
                }
                offset = end;
            }
            return null;
        }
    }

    /** Length-aware framing keeps payloads containing 0xaa intact across IO boundaries. */
    static final class Decoder {
        private final boolean v2;
        private final byte[] frame = new byte[512];
        private int size;

        Decoder(boolean v2) { this.v2 = v2; }

        void accept(byte[] data, Consumer<Frame> consumer) {
            for (byte value : data) {
                Frame packet = accept(value);
                if (packet != null) consumer.accept(packet);
            }
        }

        Frame read(InputStream stream) throws IOException {
            for (int next; (next = stream.read()) != -1;) {
                Frame packet = accept((byte) next);
                if (packet != null) return packet;
            }
            throw new IOException("Earbud closed the transport");
        }

        private Frame accept(byte value) {
            if (size == frame.length) size = 0;
            if (size == 0 && (value & 0xff) != 0xdd) return null;
            frame[size++] = value;
            if (size < 3) return null;
            int bodyLength = frame[2] & 0xff;
            if (bodyLength == 0) {
                size = 0;
                return null;
            }
            if (v2) return acceptV2(value, bodyLength);
            if (size < bodyLength + 4) return null;
            size = 0;
            if ((value & 0xff) != 0xaa) {
                if ((value & 0xff) == 0xdd) size = 1;
                return null;
            }
            return new Frame(frame[1] & 0xff, Arrays.copyOfRange(frame, 3, 3 + bodyLength));
        }

        private Frame acceptV2(byte tail, int advertised) {
            if ((tail & 0xff) != 0xaa || size < 7) return null;
            int bodyEnd = size - 2;
            // Single-field replies give the body length. Multi-field replies can give a field count.
            boolean shaped = bodyEnd - 3 == advertised || fieldCount(bodyEnd) == advertised;
            if (!shaped) return null;
            size = 0;
            if ((frame[bodyEnd] & 0xff) != checksum(frame, bodyEnd)) return null;
            return new Frame(frame[1] & 0xff, Arrays.copyOfRange(frame, 3, bodyEnd));
        }

        private int fieldCount(int end) {
            int count = 0;
            for (int cursor = 3; cursor < end; count++) {
                int length = frame[cursor] & 0xff;
                cursor += length + 1;
                if (length == 0 || cursor > end) return -1;
            }
            return count;
        }
    }
}
