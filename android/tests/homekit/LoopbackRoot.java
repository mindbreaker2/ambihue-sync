package io.github.hapjava.server.impl;
import io.github.hapjava.server.HomekitAuthInfo;
import io.github.hapjava.server.impl.http.impl.HomekitHttpServer;
import io.github.hapjava.server.impl.jmdns.JmdnsHomekitAdvertiser;
import io.github.hapjava.accessories.SwitchAccessory;
import java.net.InetAddress;
import javax.jmdns.JmDNS;
import java.util.concurrent.TimeUnit;

public class LoopbackRoot implements AutoCloseable {
 private static class NoMdns extends JmdnsHomekitAdvertiser {
  volatile int port;
  NoMdns(){ super((JmDNS)null); }
  @Override public synchronized void advertise(String label,int category,String mac,int port,int config,String setup){ this.port=port; }
  @Override public synchronized void stop(){}
 }
 final HomekitRoot root;
 final NoMdns advertiser;
 public LoopbackRoot(HomekitAuthInfo identity, SwitchAccessory accessory) throws Exception {
  advertiser=new NoMdns();
  root=new HomekitRoot("Disposable HAP Test",2,new HomekitHttpServer(InetAddress.getByName("127.0.0.1"),0,2),identity,advertiser);
  root.addAccessory(new HomekitBridge("Disposable HAP Test","fixture","fixture","fixture","0.0.0","1"));
  root.addAccessory(accessory);
  root.startAsync().get(10,TimeUnit.SECONDS);
 }
 public int port(){return advertiser.port;}
 public void close(){root.stop();}
}
