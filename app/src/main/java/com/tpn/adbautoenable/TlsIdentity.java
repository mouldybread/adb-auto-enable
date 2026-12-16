package com.tpn.adbautoenable;

import android.content.SharedPreferences;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocketFactory;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * The self-signed certificate the web server uses for HTTPS. It is made once, kept in the
 * device-protected preferences (so it is there at boot, before the first unlock) and reused,
 * so a browser that was told to accept it keeps accepting it. It is made again only when the
 * device gets an address the certificate does not name, or when it is about to expire.
 *
 * Browsers still warn about a self-signed certificate; the point is an encrypted connection and
 * a direct https:// address, not a trusted padlock.
 */
final class TlsIdentity {
    static final String KEY_PRIVATE_KEY = "tls_private_key";
    static final String KEY_CERTIFICATE = "tls_certificate";

    private static final long DAY_MS = 24L * 60 * 60 * 1000;
    private static final long VALID_DAYS = 3650;
    private static final long RENEW_BEFORE_DAYS = 30;
    private static final char[] KEYSTORE_PASSWORD = "adb-auto-enable".toCharArray();

    /** A private key with its certificate. */
    static final class Identity {
        final PrivateKey privateKey;
        final X509Certificate certificate;

        Identity(PrivateKey privateKey, X509Certificate certificate) {
            this.privateKey = privateKey;
            this.certificate = certificate;
        }
    }

    private TlsIdentity() {
    }

    /**
     * The socket factory for the web server. Uses the stored certificate when it still names
     * every address of the device, and makes and stores a new one otherwise.
     */
    // Synchronized: the web server starts on its own thread, and two starts at once must not both
    // find no certificate and each make and store a different one.
    static synchronized SSLServerSocketFactory serverSocketFactory(SharedPreferences prefs, Collection<String> hostnames)
            throws GeneralSecurityException, IOException, OperatorCreationException {
        Identity identity = load(prefs);
        if (identity == null || !isUsable(identity.certificate, hostnames)) {
            identity = generate(hostnames);
            save(prefs, identity);
        }
        return socketFactory(identity);
    }

    static Identity generate(Collection<String> hostnames)
            throws GeneralSecurityException, IOException, OperatorCreationException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"), new SecureRandom());
        KeyPair pair = generator.generateKeyPair();

        X500Name subject = new X500Name("CN=ADB Auto-Enable");
        long now = System.currentTimeMillis();
        BigInteger serial = new BigInteger(63, new SecureRandom()).add(BigInteger.ONE);

        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                subject, serial, new Date(now - DAY_MS), new Date(now + VALID_DAYS * DAY_MS),
                subject, pair.getPublic());
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature));
        builder.addExtension(Extension.extendedKeyUsage, false,
                new ExtendedKeyUsage(KeyPurposeId.id_kp_serverAuth));
        builder.addExtension(Extension.subjectAlternativeName, false, alternativeNames(hostnames));

        ContentSigner signer = new JcaContentSignerBuilder("SHA256withECDSA").build(pair.getPrivate());
        X509CertificateHolder holder = builder.build(signer);
        X509Certificate certificate = new JcaX509CertificateConverter().getCertificate(holder);
        return new Identity(pair.getPrivate(), certificate);
    }

    /** True when the certificate is not about to expire and names every IPv4 address and host name. */
    static boolean isUsable(X509Certificate certificate, Collection<String> hostnames) {
        try {
            certificate.checkValidity(new Date(System.currentTimeMillis() + RENEW_BEFORE_DAYS * DAY_MS));
        } catch (GeneralSecurityException e) {
            return false;
        }
        Set<String> named = namesIn(certificate);
        for (String name : wantedNames(hostnames)) {
            // IPv6 text has more than one spelling, so it is written into a new certificate but
            // never compared; otherwise a spelling difference would renew the certificate on
            // every start.
            if (isIpv6(name)) {
                continue;
            }
            if (!named.contains(name)) {
                return false;
            }
        }
        return true;
    }

    static String encodePrivateKey(PrivateKey key) {
        return Base64.getEncoder().encodeToString(key.getEncoded());
    }

    static String encodeCertificate(X509Certificate certificate) throws GeneralSecurityException {
        return Base64.getEncoder().encodeToString(certificate.getEncoded());
    }

    static Identity decode(String privateKey, String certificate) throws GeneralSecurityException {
        PrivateKey key = KeyFactory.getInstance("EC")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey)));
        X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(Base64.getDecoder().decode(certificate)));
        return new Identity(key, cert);
    }

    static SSLServerSocketFactory socketFactory(Identity identity) throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(KeyStore.getDefaultType());
        store.load(null, null);
        store.setKeyEntry("web", identity.privateKey, KEYSTORE_PASSWORD,
                new Certificate[] {identity.certificate});
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(store, KEYSTORE_PASSWORD);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        return context.getServerSocketFactory();
    }

    private static Identity load(SharedPreferences prefs) {
        String key = prefs.getString(KEY_PRIVATE_KEY, null);
        String certificate = prefs.getString(KEY_CERTIFICATE, null);
        if (key == null || certificate == null) {
            return null;
        }
        try {
            return decode(key, certificate);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // Unreadable: make a new one.
            return null;
        }
    }

    private static void save(SharedPreferences prefs, Identity identity) throws GeneralSecurityException {
        prefs.edit()
                .putString(KEY_PRIVATE_KEY, encodePrivateKey(identity.privateKey))
                .putString(KEY_CERTIFICATE, encodeCertificate(identity.certificate))
                .commit();
    }

    /** Lower case, without the brackets of an IPv6 literal; null for an empty name. */
    private static String normalize(String hostname) {
        if (hostname == null) {
            return null;
        }
        String name = hostname.trim().toLowerCase(Locale.ROOT);
        if (name.startsWith("[") && name.endsWith("]")) {
            name = name.substring(1, name.length() - 1);
        }
        return name.isEmpty() ? null : name;
    }

    private static boolean isIpv4(String name) {
        return name.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}");
    }

    private static boolean isIpv6(String name) {
        return name.indexOf(':') >= 0 && name.indexOf('%') < 0 && name.matches("[0-9a-f:.]+");
    }

    private static boolean isDnsName(String name) {
        return name.matches("[a-z0-9]([a-z0-9.-]*[a-z0-9])?");
    }

    /** The names the certificate has to carry: the given ones that can be written into it, plus loopback. */
    private static Set<String> wantedNames(Collection<String> hostnames) {
        Set<String> names = new LinkedHashSet<>();
        names.add("localhost");
        names.add("127.0.0.1");
        if (hostnames != null) {
            for (String hostname : hostnames) {
                String name = normalize(hostname);
                if (name == null || name.equals("0.0.0.0")) {
                    continue;
                }
                if (isIpv4(name) || isIpv6(name) || isDnsName(name)) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    private static GeneralNames alternativeNames(Collection<String> hostnames) {
        List<GeneralName> entries = new ArrayList<>();
        for (String name : wantedNames(hostnames)) {
            try {
                int type = (isIpv4(name) || isIpv6(name)) ? GeneralName.iPAddress : GeneralName.dNSName;
                entries.add(new GeneralName(type, name));
            } catch (IllegalArgumentException e) {
                // A name that cannot be written into the certificate is left out.
            }
        }
        return new GeneralNames(entries.toArray(new GeneralName[0]));
    }

    private static Set<String> namesIn(X509Certificate certificate) {
        Set<String> names = new HashSet<>();
        try {
            Collection<List<?>> entries = certificate.getSubjectAlternativeNames();
            if (entries == null) {
                return names;
            }
            for (List<?> entry : entries) {
                Object type = entry.get(0);
                // 2 is a DNS name, 7 an IP address.
                if (type instanceof Integer && ((Integer) type == 2 || (Integer) type == 7)) {
                    String name = normalize(String.valueOf(entry.get(1)));
                    if (name != null) {
                        names.add(name);
                    }
                }
            }
        } catch (GeneralSecurityException e) {
            // No readable names: nothing is covered.
        }
        return names;
    }
}
