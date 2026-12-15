package com.tpn.adbautoenable.esphome.noise;

/** The two ciphers of an encrypted connection. Each direction has its own key and counter. */
public final class NoiseTransport {
    private final byte[] sendKey;
    private final byte[] receiveKey;
    private long sendCounter;
    private long receiveCounter;

    public NoiseTransport(byte[] sendKey, byte[] receiveKey) {
        this.sendKey = sendKey.clone();
        this.receiveKey = receiveKey.clone();
    }

    public synchronized byte[] encrypt(byte[] plaintext) throws NoiseException {
        if (sendCounter < 0) {
            throw new NoiseException("The send counter is used up");
        }
        byte[] ciphertext = ChaChaPoly.encrypt(sendKey, sendCounter, new byte[0], plaintext);
        sendCounter++;
        return ciphertext;
    }

    /** The counter moves only after the tag has been checked, so a forged frame cannot use up a value. */
    public synchronized byte[] decrypt(byte[] ciphertext) throws NoiseException {
        if (receiveCounter < 0) {
            throw new NoiseException("The receive counter is used up");
        }
        byte[] plaintext = ChaChaPoly.decrypt(receiveKey, receiveCounter, new byte[0], ciphertext);
        receiveCounter++;
        return plaintext;
    }
}
