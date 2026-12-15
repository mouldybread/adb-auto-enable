package com.tpn.adbautoenable.esphome.noise;

import static com.tpn.adbautoenable.esphome.noise.NoiseTestSupport.expect;
import static com.tpn.adbautoenable.esphome.noise.NoiseTestSupport.hex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.tpn.adbautoenable.esphome.noise.NoiseTestSupport.NoiseInitiator;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * The vector was made with an independent implementation of the same pattern in Python (the
 * cryptography package for X25519, ChaCha20-Poly1305, HMAC and SHA-256), with fixed ephemeral
 * keys, for Stream Viewer's tests, and is used here unchanged. It shows that the two
 * implementations agree; it does not show that ESPHome agrees with either, which only the interop
 * test with the real client does.
 */
public class NoiseHandshakeTest {
    private final byte[] psk = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f");
    private final byte[] prologue = hex("4e6f697365415049496e69740000");
    private final byte[] initiatorKey = filled(0x11);
    private final byte[] responderKey = filled(0x22);
    private final byte[] m1 = hex(
            "7b4e909bbe7ffe44c465a220037d608ee35897d31ef972f07f74892cb0f73f13d1bc1a38b6793685dc7e2ffdf8ea0933");
    private final byte[] m2 = hex(
            "0faa684ed28867b97f4a6a2dee5df8ce974e76b7018e3f22a1c4cf2678570f207336b95933b321b1ae86673f689f5c9f");
    private final byte[] i0 = hex("6048e4b822f45aa9e70ddc431cc573e5575f6d0b46");
    private final byte[] i1 = hex("7bee947ca9b1650da49df13cb9958e2a");
    private final byte[] r0 = hex("ae254998e39c7de58e1497a3dfe006efd839b80408");

    private static byte[] filled(int value) {
        byte[] out = new byte[32];
        Arrays.fill(out, (byte) value);
        return out;
    }

    private static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test public void thePrologueOfAnEmptyClientHelloIsTheTextAndTwoZeroBytes() {
        assertArrayEquals(prologue, NoiseFrames.prologue(new byte[0]));
        assertArrayEquals(Bytes.concat(text("NoiseAPIInit"), new byte[] {0, 3, 1, 2, 3}),
                NoiseFrames.prologue(new byte[] {1, 2, 3}));
    }

    @Test public void theResponderGivesTheKnownAnswer() throws Exception {
        NoiseResponder responder = new NoiseResponder(psk, prologue, responderKey.clone());
        responder.readMessage(m1);
        assertArrayEquals(m2, responder.writeMessage());
        NoiseTransport transport = responder.split();
        assertEquals("hello", new String(transport.decrypt(i0), StandardCharsets.UTF_8));
        assertEquals(0, transport.decrypt(i1).length);
        assertArrayEquals(r0, transport.encrypt(text("world")));
    }

    @Test public void theTestInitiatorGivesTheKnownAnswer() throws Exception {
        NoiseInitiator initiator = new NoiseInitiator(psk, prologue, initiatorKey.clone());
        assertArrayEquals(m1, initiator.writeMessage());
        NoiseTransport transport = initiator.readMessage(m2);
        assertArrayEquals(i0, transport.encrypt(text("hello")));
        assertArrayEquals(i1, transport.encrypt(new byte[0]));
        assertEquals("world", new String(transport.decrypt(r0), StandardCharsets.UTF_8));
    }

    @Test public void twoSidesWithRandomKeysAgreeAndTalkBothWays() throws Exception {
        NoiseInitiator initiator = new NoiseInitiator(psk, prologue);
        NoiseResponder responder = new NoiseResponder(psk, prologue);
        responder.readMessage(initiator.writeMessage());
        NoiseTransport fromInitiator = initiator.readMessage(responder.writeMessage());
        NoiseTransport fromResponder = responder.split();
        for (int i = 0; i < 5; i++) {
            byte[] message = text("message " + i);
            assertArrayEquals(message, fromResponder.decrypt(fromInitiator.encrypt(message)));
            assertArrayEquals(message, fromInitiator.decrypt(fromResponder.encrypt(message)));
        }
    }

    @Test public void aDifferentKeyFailsWithTheMacFailureText() {
        byte[] other = psk.clone();
        other[0] = 99;
        NoiseException e = expect(NoiseException.class,
                () -> new NoiseResponder(other, prologue).readMessage(m1));
        assertEquals(NoiseReject.MAC_FAILURE, e.getRejectReason());
    }

    @Test public void aDifferentPrologueFails() {
        NoiseException e = expect(NoiseException.class,
                () -> new NoiseResponder(psk, NoiseFrames.prologue(new byte[] {1})).readMessage(m1));
        assertEquals(NoiseReject.MAC_FAILURE, e.getRejectReason());
    }

    @Test public void aChangedByteOfTheMessageFails() {
        for (int index : new int[] {0, 31, 32, 47}) {
            byte[] bad = m1.clone();
            bad[index] = (byte) (bad[index] ^ 1);
            expect(NoiseException.class, () -> new NoiseResponder(psk, prologue).readMessage(bad));
        }
    }

    @Test public void aMessageThatIsTooShortFails() {
        NoiseException e = expect(NoiseException.class,
                () -> new NoiseResponder(psk, prologue).readMessage(Arrays.copyOf(m1, 47)));
        assertEquals(NoiseReject.BAD_LENGTH, e.getRejectReason());
    }

    @Test public void aPointOfLowOrderIsRefused() throws Exception {
        byte[] message = NoiseTestSupport.lowOrderMessage(psk, prologue);
        NoiseResponder responder = new NoiseResponder(psk, prologue, responderKey.clone());
        responder.readMessage(message);
        expect(NoiseException.class, responder::writeMessage);
    }

    @Test public void theStepsMustComeInOrderAndOnlyOnce() throws Exception {
        NoiseResponder first = new NoiseResponder(psk, prologue, responderKey.clone());
        expect(NoiseException.class, first::writeMessage);
        NoiseResponder second = new NoiseResponder(psk, prologue, responderKey.clone());
        second.readMessage(m1);
        expect(NoiseException.class, () -> second.readMessage(m1));
        NoiseResponder third = new NoiseResponder(psk, prologue, responderKey.clone());
        expect(NoiseException.class, third::split);
    }

    @Test public void theAllZeroKeyAndAKeyOfTheWrongSizeAreRefused() {
        expect(IllegalArgumentException.class, () -> new NoiseResponder(new byte[32], prologue));
        expect(IllegalArgumentException.class, () -> new NoiseResponder(filled(1), prologue).split());
        byte[] short31 = new byte[31];
        Arrays.fill(short31, (byte) 1);
        expect(IllegalArgumentException.class, () -> new NoiseResponder(short31, prologue));
    }

    @Test public void aTransportFrameCannotBeReplayedReorderedOrAltered() throws Exception {
        NoiseInitiator initiator = new NoiseInitiator(psk, prologue);
        NoiseResponder responder = new NoiseResponder(psk, prologue);
        responder.readMessage(initiator.writeMessage());
        NoiseTransport sender = initiator.readMessage(responder.writeMessage());
        NoiseTransport receiver = responder.split();
        byte[] first = sender.encrypt(text("one"));
        byte[] second = sender.encrypt(text("two"));
        expect(NoiseException.class, () -> receiver.decrypt(second));
        assertEquals("one", new String(receiver.decrypt(first), StandardCharsets.UTF_8));
        expect(NoiseException.class, () -> receiver.decrypt(first));
        byte[] tampered = sender.encrypt(text("three"));
        tampered[0] = (byte) (tampered[0] ^ 1);
        expect(NoiseException.class, () -> receiver.decrypt(tampered));
    }

    @Test public void aFrameTooShortToHoldATagFails() {
        NoiseTransport transport = new NoiseTransport(filled(1), filled(2));
        expect(NoiseException.class, () -> transport.decrypt(new byte[15]));
    }

    @Test public void theCipherNameInUseIsOneOfTheKnownNames() {
        String name = ChaChaPoly.transformName();
        assertNotNull(name);
        assertEquals(true, name.equals("ChaCha20-Poly1305") || name.equals("ChaCha20/Poly1305/NoPadding"));
    }

    @Test public void framesHaveTheIndicatorAndABigEndianSize() {
        assertArrayEquals(new byte[] {1, 0, 3, 7, 8, 9}, NoiseFrames.frame(new byte[] {7, 8, 9}));
        byte[] big = NoiseFrames.frame(new byte[300]);
        assertEquals(1, big[0]);
        assertEquals(1, big[1]);
        assertEquals(44, big[2]);
    }

    @Test public void theRejectFrameIsAStatusByteOfOneAndTheText() {
        byte[] frame = NoiseFrames.rejectFrame(NoiseReject.MAC_FAILURE);
        assertEquals(1, frame[0]);
        assertEquals(22, frame[2]);
        assertEquals(1, frame[3]);
        assertEquals(NoiseReject.MAC_FAILURE,
                new String(frame, 4, frame.length - 4, StandardCharsets.US_ASCII));
    }

    @Test public void theServerHelloIsTheProtocolTheNameAndTheLowerCaseMacEachEndedByAZero() {
        byte[] expected = Bytes.concat(new byte[] {1}, text("adb-test"), new byte[] {0},
                text("02ab0000000f"), new byte[] {0});
        assertArrayEquals(expected, NoiseFrames.serverHello("adb-test", "02:AB:00:00:00:0F"));
    }

    @Test public void theFrameReaderRefusesABadIndicatorAndAFrameOverTheLimitBeforeReadingIt() throws Exception {
        NoiseFrameReader bad = new NoiseFrameReader(new ByteArrayInputStream(new byte[] {0, 0, 0}));
        NoiseException badIndicator = expect(NoiseException.class, () -> bad.read(10, null));
        assertEquals(NoiseReject.BAD_INDICATOR, badIndicator.getRejectReason());
        NoiseFrameReader big = new NoiseFrameReader(new ByteArrayInputStream(new byte[] {1, 0, 11}));
        NoiseException tooBig = expect(NoiseException.class, () -> big.read(10, "x"));
        assertEquals("x", tooBig.getRejectReason());
        NoiseFrameReader ok = new NoiseFrameReader(
                new ByteArrayInputStream(new byte[] {1, 0, 2, 5, 6, 1, 0, 0}));
        assertArrayEquals(new byte[] {5, 6}, ok.read(10, null));
        assertEquals(0, ok.read(10, null).length);
        assertNull(ok.read(10, null));
    }

    @Test public void aFrameThatIsCutShortFails() {
        NoiseFrameReader cut = new NoiseFrameReader(new ByteArrayInputStream(new byte[] {1, 0, 5, 1, 2}));
        expect(NoiseException.class, () -> cut.read(10, null));
        NoiseFrameReader header = new NoiseFrameReader(new ByteArrayInputStream(new byte[] {1, 0}));
        expect(NoiseException.class, () -> header.read(10, null));
    }
}
