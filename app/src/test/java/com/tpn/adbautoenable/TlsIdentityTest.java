package com.tpn.adbautoenable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class TlsIdentityTest {
    private static final List<String> HOSTS =
            Arrays.asList("192.168.1.50", "127.0.0.1", "localhost", "[::1]");

    @Test
    public void generatedCertificateNamesEveryAddress() throws Exception {
        TlsIdentity.Identity identity = TlsIdentity.generate(HOSTS);
        assertTrue(TlsIdentity.isUsable(identity.certificate, HOSTS));
        assertTrue(TlsIdentity.isUsable(identity.certificate, Collections.<String>emptyList()));
    }

    @Test
    public void aNewAddressMakesTheCertificateUnusable() throws Exception {
        TlsIdentity.Identity identity = TlsIdentity.generate(HOSTS);
        assertFalse(TlsIdentity.isUsable(identity.certificate, Arrays.asList("192.168.1.51", "localhost")));
    }

    @Test
    public void addressesAreComparedWithoutCaseOrBrackets() throws Exception {
        TlsIdentity.Identity identity = TlsIdentity.generate(Arrays.asList("192.168.1.50", "MyBox.local"));
        assertTrue(TlsIdentity.isUsable(identity.certificate, Arrays.asList("mybox.LOCAL", "192.168.1.50", "[::1]")));
    }

    @Test
    public void namesThatCannotBeWrittenAreIgnored() throws Exception {
        List<String> odd = Arrays.asList("192.168.1.50", "fe80::1%wlan0", "bad name!", "0.0.0.0", "", null);
        TlsIdentity.Identity identity = TlsIdentity.generate(odd);
        assertTrue(TlsIdentity.isUsable(identity.certificate, odd));
    }

    @Test
    public void keyAndCertificateSurviveStorage() throws Exception {
        TlsIdentity.Identity identity = TlsIdentity.generate(HOSTS);
        TlsIdentity.Identity back = TlsIdentity.decode(
                TlsIdentity.encodePrivateKey(identity.privateKey),
                TlsIdentity.encodeCertificate(identity.certificate));
        assertEquals(identity.certificate, back.certificate);
        assertEquals(identity.privateKey, back.privateKey);
        assertTrue(TlsIdentity.isUsable(back.certificate, HOSTS));
    }

    @Test
    public void aSocketFactoryCanBeBuilt() throws Exception {
        assertNotNull(TlsIdentity.socketFactory(TlsIdentity.generate(HOSTS)));
    }
}
