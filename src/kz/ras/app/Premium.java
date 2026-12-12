package kz.ras.app;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Проверка кода активации. Код подписан ключом premium.key и подходит только к одному номеру телефона приложения. */
final class Premium {
    private static final String PUBLIC_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEgw09zIo5kOFoQ2lWsKT952HWkG9oHIby3GtQvKGRNkdcP7Pdu0eOj5iO2r8RrUj+jiO0LbxJmVFkuoGLJ0BYzg==";
    private static final Pattern CODE = Pattern.compile("PRO-([A-Z2-7]+)");

    static boolean valid(String phone, String text) {
        Matcher m = CODE.matcher(text.toUpperCase(Locale.ROOT));
        if (!m.find()) return false;
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(PUBLIC_KEY))));
            s.update(("raspisanie-premium-1:" + phone.replace("-", "")).getBytes("UTF-8"));
            return s.verify(Theme.unbase32(m.group(1)));
        } catch (GeneralSecurityException | java.io.UnsupportedEncodingException | RuntimeException e) {
            return false;
        }
    }
}
