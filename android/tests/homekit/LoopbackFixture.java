import io.github.doc_clemens.ambihue.HomeKitIdentity;
import io.github.hapjava.server.impl.LoopbackRoot;
import io.github.hapjava.accessories.SwitchAccessory;
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback;
import java.util.concurrent.CompletableFuture;
import java.nio.file.*;
import java.io.*;

public class LoopbackFixture {
 static class TestSwitch implements SwitchAccessory {
  volatile boolean state;
  public int getId(){return 2;}
  public CompletableFuture<String> getName(){return CompletableFuture.completedFuture("Fixture switch");}
  public CompletableFuture<String> getSerialNumber(){return getName();}
  public CompletableFuture<String> getModel(){return getName();}
  public CompletableFuture<String> getManufacturer(){return getName();}
  public CompletableFuture<String> getFirmwareRevision(){return CompletableFuture.completedFuture("0.0.0");}
  public void identify(){}
  public CompletableFuture<Boolean> getSwitchState(){return CompletableFuture.completedFuture(state);}
  public CompletableFuture<Void> setSwitchState(boolean s){state=s;return CompletableFuture.completedFuture(null);}
  public void subscribeSwitchState(HomekitCharacteristicChangeCallback c){}
  public void unsubscribeSwitchState(){}
 }
 public static void main(String[] args) {
  try { run(args); System.exit(0); } catch(Throwable failure) { System.exit(1); }
 }
 static void run(String[] args) throws Exception {
  Path dir=Path.of(args[0]);
  IdentityChecks.TestContext context=new IdentityChecks.TestContext();
  TestSwitch accessory=new TestSwitch();
  HomeKitIdentity identity=new HomeKitIdentity(context);
  try(LoopbackRoot server=new LoopbackRoot(identity,accessory)) {
   Files.writeString(dir.resolve("first"),server.port()+"\n"+identity.getPin());
   if(!"restart".equals(new BufferedReader(new InputStreamReader(System.in)).readLine())) return;
   if(!identity.hasUser() || !accessory.state) throw new AssertionError("Authenticated switch write/pairing did not persist");
  }
  HomeKitIdentity restarted=new HomeKitIdentity(context);
  try(LoopbackRoot server=new LoopbackRoot(restarted,accessory)){
   Files.writeString(dir.resolve("second"),Integer.toString(server.port()));
   while(!Files.exists(dir.resolve("done"))) Thread.sleep(100);
   if(accessory.state) throw new AssertionError("Authenticated restart switch write did not persist");
  }
 }
}
