package io.github.doc_clemens.ambihue;

import io.github.hapjava.server.HomekitAuthInfo;
import io.github.hapjava.server.impl.HomekitServer;
import java.math.BigInteger;

/** Throw-away HomeKit identity, already "paired" with a synthetic controller. */
public class TestAuthInfo implements HomekitAuthInfo {
  private final String mac = HomekitServer.generateMac();
  private final BigInteger salt = HomekitServer.generateSalt();
  private final byte[] key;

  public TestAuthInfo() throws Exception { key = HomekitServer.generateKey(); }

  @Override public String getPin() { return "031-45-154"; }
  @Override public String getMac() { return mac; }
  @Override public BigInteger getSalt() { return salt; }
  @Override public byte[] getPrivateKey() { return key; }
  @Override public String getSetupId() { return "TEST"; }
  @Override public void createUser(String username, byte[] publicKey) {}
  @Override public void removeUser(String username) {}
  @Override public byte[] getUserPublicKey(String username) { return null; }
  @Override public boolean hasUser() { return true; }
}
