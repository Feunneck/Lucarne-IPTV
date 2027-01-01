package android.net.nsd

import java.net.InetAddress
import javax.jmdns.*

/** La découverte des télés et des téléphones sur le Wi-Fi, par le protocole Bonjour. */
class NsdServiceInfo { var serviceName: String = ""; var serviceType: String = ""; var port = 0; var host: InetAddress? = null; val attributes = HashMap<String, ByteArray?>(); fun setAttribute(k: String, v: String) { attributes[k] = v.toByteArray() }; internal var fiche: ServiceInfo? = null }
object NsdManager {
    const val PROTOCOL_DNS_SD = 1; const val FAILURE_INTERNAL_ERROR = 0
    interface RegistrationListener { fun onRegistrationFailed(i: NsdServiceInfo, e: Int); fun onUnregistrationFailed(i: NsdServiceInfo, e: Int); fun onServiceRegistered(i: NsdServiceInfo); fun onServiceUnregistered(i: NsdServiceInfo) }
    interface DiscoveryListener { fun onStartDiscoveryFailed(t: String, e: Int); fun onStopDiscoveryFailed(t: String, e: Int); fun onDiscoveryStarted(t: String); fun onDiscoveryStopped(t: String); fun onServiceFound(i: NsdServiceInfo); fun onServiceLost(i: NsdServiceInfo) }
    interface ResolveListener { fun onResolveFailed(i: NsdServiceInfo, e: Int); fun onServiceResolved(i: NsdServiceInfo) }
    private val fil = java.util.concurrent.Executors.newCachedThreadPool { Thread(it, "bonjour").apply { isDaemon = true } }
    /** L'adresse du réseau de la maison, pas celle d'un réseau virtuel (VPN, machine virtuelle…). */
    fun adresse(): InetAddress? = runCatching { java.net.DatagramSocket().use { it.connect(InetAddress.getByName("192.0.2.1"), 9); it.localAddress }.takeIf { it.isSiteLocalAddress } }.getOrNull()
        ?: java.net.NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback && !it.isVirtual }.flatMap { it.inetAddresses.asSequence() }.firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }
    private val dns: JmDNS by lazy { JmDNS.create(adresse() ?: InetAddress.getLocalHost()) }
    private val poses = HashMap<RegistrationListener, ServiceInfo>(); private val ecoutes = HashMap<DiscoveryListener, Pair<String, ServiceListener>>()
    private fun type(t: String) = t.trimEnd('.') + ".local."
    fun registerService(i: NsdServiceInfo, p: Int, l: RegistrationListener) { fil.execute { runCatching { val s = ServiceInfo.create(type(i.serviceType), i.serviceName, i.port, 0, 0, i.attributes.mapValues { String(it.value ?: ByteArray(0)) }); dns.registerService(s); synchronized(poses) { poses[l] = s }; i.serviceName = s.name; l.onServiceRegistered(i) }.onFailure { l.onRegistrationFailed(i, 0) } } }
    fun unregisterService(l: RegistrationListener) { synchronized(poses) { poses.remove(l) }?.let { s -> fil.execute { runCatching { dns.unregisterService(s) } } } }
    fun discoverServices(t: String, p: Int, l: DiscoveryListener) { fil.execute { runCatching {
        val e = object : ServiceListener {
            override fun serviceAdded(x: ServiceEvent) { l.onServiceFound(info(x)) }; override fun serviceRemoved(x: ServiceEvent) { l.onServiceLost(info(x)) }; override fun serviceResolved(x: ServiceEvent) {}
            private fun info(x: ServiceEvent) = NsdServiceInfo().apply { serviceName = x.name; serviceType = t }
        }
        synchronized(ecoutes) { ecoutes[l] = type(t) to e }; dns.addServiceListener(type(t), e); l.onDiscoveryStarted(t) }.onFailure { l.onStartDiscoveryFailed(t, 0) } } }
    fun stopServiceDiscovery(l: DiscoveryListener) { synchronized(ecoutes) { ecoutes.remove(l) }?.let { (t, e) -> fil.execute { runCatching { dns.removeServiceListener(t, e) }; l.onDiscoveryStopped(t) } } }
    fun resolveService(i: NsdServiceInfo, l: ResolveListener) { fil.execute { val s = runCatching { dns.getServiceInfo(type(i.serviceType), i.serviceName, 4000) }.getOrNull(); val h = s?.inet4Addresses?.firstOrNull() ?: s?.inet6Addresses?.firstOrNull()
        if (s == null || h == null) l.onResolveFailed(i, 0) else { i.host = h; i.port = s.port; for (k in s.propertyNames) i.attributes[k] = s.getPropertyBytes(k); l.onServiceResolved(i) } } }
}
