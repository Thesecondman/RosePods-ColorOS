package dev.rosepods.coloros;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import org.junit.Test;

public class RoseProtocolTest {
    @Test public void offersOnlyTheThreeOtherModes() {
        assertArrayEquals(new int[]{2, 3, 4}, RoseProtocol.alternativeModes(1));
        assertArrayEquals(new int[]{1, 3, 4}, RoseProtocol.alternativeModes(2));
        assertArrayEquals(new int[]{1, 2, 4}, RoseProtocol.alternativeModes(3));
        assertArrayEquals(new int[]{1, 2, 3}, RoseProtocol.alternativeModes(4));
        assertArrayEquals(new int[]{2, 3, 4}, RoseProtocol.alternativeModes(5));
        assertArrayEquals(new int[0], RoseProtocol.alternativeModes(-1));
    }

    @Test public void confirmsV2WriteAndReadUseDifferentFrames() {
        assertArrayEquals(hex("ff000209040eaa"), RoseProtocol.v2Command(0, RoseProtocol.MODE, 4));
        assertArrayEquals(hex("ff0102fa0905aa"), RoseProtocol.v2Command(1, 0xfa, RoseProtocol.MODE));
        assertFalse(RoseProtocol.isRequestedMode(5));
    }

    @Test public void readsSplitRsCommonFrameAndOmitsAmbiguousBoxZero() {
        assertArrayEquals(hex("ff000ffa010708090c0d0e122a2b2c2d2e33aa"), RoseProtocol.openFeelReadInfo());
        RoseProtocol.Decoder decoder = new RoseProtocol.Decoder(false);
        List<RoseProtocol.Frame> frames = new ArrayList<>();
        decoder.accept(hex("dd00040c"), frames::add);
        assertEquals(0, frames.size());
        decoder.accept(hex("403d00aadd00040caa3d2caa"), frames::add);
        assertEquals(new Battery(-1, 64, 61, -1, 0), frames.get(0).battery(false));
        assertEquals(new Battery(-1, 42, 61, 44, 1), frames.get(1).battery(false));
    }

    @Test public void rejectsBadV2ChecksumAndReportsModeSeparatelyFromAcknowledgement() throws Exception {
        RoseProtocol.Decoder decoder = new RoseProtocol.Decoder(true);
        ByteArrayInputStream stream = new ByteArrayInputStream(hex("dd01020904ff aadd0002fe00dd aa dd01020904edaa"));
        RoseProtocol.Frame ack = decoder.read(stream);
        assertEquals(RoseProtocol.ACK, ack.type());
        assertEquals(0, ack.value());
        RoseProtocol.Frame report = decoder.read(stream);
        assertEquals(1, report.sequence());
        assertEquals(RoseProtocol.MODE, report.type());
        assertEquals(4, report.value());
    }

    @Test public void ceramicBatteryReadsChargingAndKeepsMissingEarUnknown() {
        assertEquals(new Battery(-1, 93, -1, 82, 1), RoseProtocol.battery(hex("dd7f52"), true));
        assertNull(RoseProtocol.battery(hex("3132"), true));
    }

    @Test public void decodesModeAndBatteryWhenV2HeaderCountsFields() throws Exception {
        byte[] packet = hex("dd4502020903040c64aa1e00aa");
        int checksum = 0;
        for (int i = 0; i < packet.length - 2; i++) checksum += packet[i] & 0xff;
        packet[packet.length - 2] = (byte) checksum;
        RoseProtocol.Frame reply = new RoseProtocol.Decoder(true).read(new ByteArrayInputStream(packet));
        assertEquals(3, reply.field(RoseProtocol.MODE).value());
        assertEquals(new Battery(-1, 100, 42, 30, 2), reply.field(RoseProtocol.BATTERY).battery(true));
    }

    @Test public void onlyTargetsTheTwoHeadsetsAndKnownNames() {
        assertEquals(Headset.OPENFEEL, Headset.fromName("ROSE OpenFree"));
        assertEquals(Headset.CERAMICS_U, Headset.fromName("ROSE CERAMICS-U"));
        assertNull(Headset.fromName("ROSE OpenFeel MK2"));
        assertNull(Headset.fromName("ROSE CERAMICS ULTRA"));
    }

    private static byte[] hex(String value) { return HexFormat.of().parseHex(value.replace(" ", "")); }
}
