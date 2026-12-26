package io.github.doc_clemens.ambihue;

import io.github.hapjava.accessories.SwitchAccessory;
import io.github.hapjava.characteristics.HomekitCharacteristicChangeCallback;
import java.util.concurrent.CompletableFuture;

public class TestSwitch implements SwitchAccessory {
  public volatile boolean state;
  public volatile HomekitCharacteristicChangeCallback callback;

  private static CompletableFuture<String> text(String s) { return CompletableFuture.completedFuture(s); }
  @Override public int getId() { return 2; }
  @Override public CompletableFuture<String> getName() { return text("Test switch"); }
  @Override public CompletableFuture<String> getSerialNumber() { return text("test"); }
  @Override public CompletableFuture<String> getModel() { return text("test"); }
  @Override public CompletableFuture<String> getManufacturer() { return text("test"); }
  @Override public CompletableFuture<String> getFirmwareRevision() { return text("0.0.0"); }
  @Override public void identify() {}
  @Override public CompletableFuture<Boolean> getSwitchState() { return CompletableFuture.completedFuture(state); }
  @Override public CompletableFuture<Void> setSwitchState(boolean s) { state = s; return CompletableFuture.completedFuture(null); }
  @Override public void subscribeSwitchState(HomekitCharacteristicChangeCallback c) { callback = c; }
  @Override public void unsubscribeSwitchState() { callback = null; }
}
