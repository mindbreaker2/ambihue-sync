package android.net.nsd
class NsdServiceInfo { val host:java.net.InetAddress?=null }
class NsdManager {
 interface DiscoveryListener {fun onServiceFound(s:NsdServiceInfo);fun onDiscoveryStarted(t:String);fun onDiscoveryStopped(t:String);fun onServiceLost(s:NsdServiceInfo);fun onStartDiscoveryFailed(t:String,e:Int);fun onStopDiscoveryFailed(t:String,e:Int)}
 interface ResolveListener {fun onResolveFailed(si:NsdServiceInfo,e:Int);fun onServiceResolved(si:NsdServiceInfo)}
 fun resolveService(s:NsdServiceInfo,l:ResolveListener):Unit=error("No network discovery")
 fun discoverServices(type:String,proto:Int,l:DiscoveryListener):Unit=error("No network discovery")
 fun stopServiceDiscovery(l:DiscoveryListener){}
 companion object {const val PROTOCOL_DNS_SD=1}
}
