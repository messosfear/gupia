package dev.gupia.ide.toolchain;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;

public class KeyStoreManagerTest {

    @Test
    public void loadsJksKeystore() throws Exception {
        SigningConfig config = KeyStoreManager.load(debugKeystore(), "gupia12",
                "gupia", "gupia12");
        assertNotNull(config.privateKey);
        assertNotNull(config.certificate);
        assertTrue(config.privateKey.getAlgorithm().equalsIgnoreCase("RSA"));
        assertTrue(config.alias.equals("gupia"));
    }

    @Test(expected = Exception.class)
    public void rejectsWrongJksPassword() throws Exception {
        KeyStoreManager.load(debugKeystore(), "gupia12", "gupia", "wrong-password");
    }

    private static File debugKeystore() {
        File file = new File("gupia-debug.jks");
        if (!file.isFile()) {
            file = new File("../gupia-debug.jks");
        }
        assertTrue("debug keystore missing: " + file.getAbsolutePath(), file.isFile());
        return file;
    }
}
