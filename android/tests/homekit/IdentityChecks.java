import android.content.Context;
import android.content.SharedPreferences;
import io.github.doc_clemens.ambihue.HomeKitIdentity;
import java.util.*;
public class IdentityChecks {
 static class Store implements SharedPreferences {
  final Map<String,Object> values = new HashMap<>();
  public Map<String,?> getAll(){ return new HashMap<>(values); }
  public String getString(String k,String d){ return (String)values.getOrDefault(k,d); }
  public boolean getBoolean(String k,boolean d){ return (boolean)values.getOrDefault(k,d); }
  public Editor edit(){ return new Editor(){
   final Map<String,Object> updates=new HashMap<>();
   public Editor putString(String k,String v){ updates.put(k,v); return this; }
   public Editor putBoolean(String k,boolean v){ updates.put(k,v); return this; }
   public Editor remove(String k){ updates.put(k,null); return this; }
   public boolean commit(){ updates.forEach((k,v)->{if(v==null) values.remove(k);else values.put(k,v);}); return true; }
   public void apply(){ commit(); }
  }; }
 }
 static class TestContext extends Context {
  final Map<String,Store> stores=new HashMap<>();
  public SharedPreferences getSharedPreferences(String n,int m){ return stores.computeIfAbsent(n,k->new Store()); }
 }
 static void check(boolean b){ if(!b) throw new AssertionError("HomeKit fixture failed"); }
 public static void main(String[] args) throws Exception {
  TestContext c=new TestContext();
  HomeKitIdentity original=new HomeKitIdentity(c);
  byte[] key=original.getPrivateKey();
  byte[] pub=new byte[32]; Arrays.fill(pub,(byte)7);
  check(!original.hasUser());
  original.createUser("fixture-controller",pub,true);
  HomeKitIdentity restarted=new HomeKitIdentity(c);
  check(original.getPin().matches("[0-9]{3}-[0-9]{2}-[0-9]{3}"));
  check(original.getPin().equals(restarted.getPin()));
  check(original.getMac().equals(restarted.getMac()));
  check(original.getSetupId().equals(restarted.getSetupId()));
  check(original.getSalt().equals(restarted.getSalt()));
  check(Arrays.equals(key,restarted.getPrivateKey()));
  key[0]^=1; check(!Arrays.equals(key,restarted.getPrivateKey()));
  check(restarted.hasUser() && restarted.userIsAdmin("fixture-controller"));
  check(Arrays.equals(pub,restarted.getUserPublicKey("fixture-controller")));
  check(restarted.getUserPublicKey("unpaired-controller")==null);
  restarted.removeUser("fixture-controller");
  check(!new HomeKitIdentity(c).hasUser());
  System.out.println("Compiled production HomeKit identity persistence and controller storage passed");
 }
}
