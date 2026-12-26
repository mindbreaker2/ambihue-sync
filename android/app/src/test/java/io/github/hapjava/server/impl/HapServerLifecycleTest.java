package io.github.hapjava.server.impl;

import static org.junit.Assert.*;

import io.github.doc_clemens.ambihue.TestAuthInfo;
import io.github.doc_clemens.ambihue.TestSwitch;
import io.github.hapjava.server.impl.http.impl.HomekitHttpServer;
import io.github.hapjava.server.impl.jmdns.JmdnsHomekitAdvertiser;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import javax.jmdns.JmDNS;
import org.junit.Test;

/** Real HAP/Netty server on loopback; mDNS is replaced so nothing is announced on the network. */
public class HapServerLifecycleTest {
  private static class NoMdns extends JmdnsHomekitAdvertiser {
    NoMdns() { super((JmDNS) null); }
    @Override public synchronized void advertise(String l, int c, String m, int p, int i, String s) {}
    @Override public synchronized void stop() {}
  }

  private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

  private static int freePort() throws Exception {
    try (ServerSocket s = new ServerSocket(0, 1, LOOPBACK)) { return s.getLocalPort(); }
  }

  private static HomekitRoot start(int port, TestSwitch accessory) throws Exception {
    HomekitRoot root = new HomekitRoot("Test", 2, new HomekitHttpServer(LOOPBACK, port, 2), new TestAuthInfo(), new NoMdns());
    root.addAccessory(new HomekitBridge("Test", "t", "t", "t", "0.0.0", "1"));
    root.addAccessory(accessory);
    root.allowUnauthenticatedRequests(true);
    root.startAsync().get(10, TimeUnit.SECONDS);
    return root;
  }

  private static Socket connect(int port) throws Exception {
    Socket s = new Socket();
    s.connect(new InetSocketAddress(LOOPBACK, port), 2000);
    s.setSoTimeout(5000);
    return s;
  }

  /** Subscribes to the switch like the Home app does (the server ignores ids that are not eventable). */
  private static void subscribe(Socket s) throws Exception {
    for (int iid = 1; iid < 16; iid++) {
      String body = "{\"characteristics\":[{\"aid\":2,\"iid\":" + iid + ",\"ev\":true}]}";
      s.getOutputStream().write(("PUT /characteristics HTTP/1.1\r\nHost: x\r\nContent-Length: " + body.length() + "\r\n\r\n" + body)
          .getBytes(StandardCharsets.UTF_8));
      assertTrue(s.getInputStream().read(new byte[4096]) > 0);
    }
  }

  private static void eventually(String message, java.util.function.BooleanSupplier c) throws Exception {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    while (!c.getAsBoolean()) {
      if (System.nanoTime() > end) fail(message);
      Thread.sleep(20);
    }
  }

  @Test public void stoppedServerFreesItsPortForAnImmediateRestart() throws Exception {
    int port = freePort();
    for (int i = 0; i < 3; i++) {
      HomekitRoot root = start(port, new TestSwitch());
      try (Socket s = connect(port)) { assertTrue(s.isConnected()); } finally { root.stop(); }
    }
  }

  @Test public void stopDisconnectsControllersSoTheyReconnect() throws Exception {
    int port = freePort();
    HomekitRoot root = start(port, new TestSwitch());
    try (Socket s = connect(port)) {
      subscribe(s);
      s.setSoTimeout(1000);
      root.stop();
      assertEquals("controller still connected to a stopped server", -1, s.getInputStream().read());
    }
  }

  @Test public void closedControllerConnectionReleasesItsSubscriptions() throws Exception {
    int port = freePort();
    TestSwitch accessory = new TestSwitch();
    HomekitRoot root = start(port, accessory);
    try {
      try (Socket s = connect(port)) {
        subscribe(s);
        eventually("subscription was not registered", () -> accessory.callback != null);
      }
      eventually("dead controller is still subscribed", () -> accessory.callback == null);
    } finally { root.stop(); }
  }
}
