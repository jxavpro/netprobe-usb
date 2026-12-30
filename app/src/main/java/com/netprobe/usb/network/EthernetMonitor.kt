package com.netprobe.usb.network

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.netprobe.usb.model.EthernetLinkState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.Inet6Address

/**
 * Monitors Android's Ethernet transport (USB NIC managed by kernel driver) via ConnectivityManager
 * and extracts interface name, IP/CIDR, subnet mask, default gateway, DNS servers, and validation state.
 */
class EthernetMonitor(
    private val connectivityManager: ConnectivityManager
) {
    private val _linkState = MutableStateFlow(EthernetLinkState())
    val linkState: StateFlow<EthernetLinkState> = _linkState.asStateFlow()

    @Volatile
    var activeEthernetNetwork: Network? = null
        private set

    private var callbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            activeEthernetNetwork = network
            updateFromNetwork(network)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            activeEthernetNetwork = network
            val caps = connectivityManager.getNetworkCapabilities(network)
            _linkState.value = buildLinkState(linkProperties, caps)
        }

        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            if (networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                activeEthernetNetwork = network
                val props = connectivityManager.getLinkProperties(network)
                _linkState.value = buildLinkState(props, networkCapabilities)
            }
        }

        override fun onLost(network: Network) {
            if (activeEthernetNetwork == network) {
                activeEthernetNetwork = null
                _linkState.value = EthernetLinkState(isConnected = false)
            }
        }
    }

    fun start() {
        if (callbackRegistered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            // Do NOT require NET_CAPABILITY_INTERNET so isolated/no-internet switches are still monitored
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            connectivityManager.registerNetworkCallback(request, networkCallback)
            callbackRegistered = true
        }
        refreshNow()
    }

    fun stop() {
        if (!callbackRegistered) return
        runCatching {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        }
        callbackRegistered = false
    }

    fun refreshNow() {
        val current = activeEthernetNetwork
        if (current != null) {
            val caps = connectivityManager.getNetworkCapabilities(current)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) {
                updateFromNetwork(current)
                return
            }
        }

        @Suppress("DEPRECATION")
        val ethNetwork = connectivityManager.allNetworks.firstOrNull { net ->
            connectivityManager.getNetworkCapabilities(net)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        }
        activeEthernetNetwork = ethNetwork
        if (ethNetwork != null) {
            updateFromNetwork(ethNetwork)
        } else {
            _linkState.value = EthernetLinkState(isConnected = false)
        }
    }

    private fun updateFromNetwork(network: Network) {
        val props = connectivityManager.getLinkProperties(network)
        val caps = connectivityManager.getNetworkCapabilities(network)
        _linkState.value = buildLinkState(props, caps)
    }

    private fun buildLinkState(
        linkProperties: LinkProperties?,
        caps: NetworkCapabilities?
    ): EthernetLinkState {
        if (linkProperties == null) {
            return EthernetLinkState(isConnected = false)
        }

        val ipv4LinkAddr = linkProperties.linkAddresses
            .firstOrNull { it.address is Inet4Address }
        val ipv4Address = ipv4LinkAddr?.address?.hostAddress
        val ipv4Prefix = ipv4LinkAddr?.prefixLength

        val ipv6Addresses = linkProperties.linkAddresses
            .filter { it.address is Inet6Address }
            .mapNotNull { la ->
                la.address.hostAddress?.substringBefore('%')?.let { "$it/${la.prefixLength}" }
            }

        val ipv4Gateway = linkProperties.routes
            .firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }
            ?.gateway?.hostAddress
            ?: linkProperties.routes
                .firstOrNull { it.gateway is Inet4Address && !it.gateway!!.isAnyLocalAddress }
                ?.gateway?.hostAddress

        val ipv6Gateway = linkProperties.routes
            .firstOrNull { it.isDefaultRoute && it.gateway is Inet6Address && !it.gateway!!.isAnyLocalAddress }
            ?.gateway?.hostAddress?.substringBefore('%')

        val dnsServers = linkProperties.dnsServers
            .mapNotNull { it.hostAddress?.substringBefore('%') }
            .distinct()

        val mtu = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            linkProperties.mtu.takeIf { it > 0 }
        } else {
            null
        }

        return EthernetLinkState(
            isConnected = true,
            interfaceName = linkProperties.interfaceName,
            ipv4Address = ipv4Address,
            ipv4PrefixLength = ipv4Prefix,
            ipv4SubnetMask = ipv4Prefix?.let { prefixLengthToSubnetMask(it) },
            ipv6Addresses = ipv6Addresses,
            ipv4Gateway = ipv4Gateway,
            ipv6Gateway = ipv6Gateway,
            dnsServers = dnsServers,
            domain = linkProperties.domains?.takeIf { it.isNotBlank() },
            mtu = mtu,
            hasInternetCapability = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            isValidated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        )
    }

    companion object {
        fun prefixLengthToSubnetMask(prefixLength: Int): String {
            val clamped = prefixLength.coerceIn(0, 32)
            val mask = if (clamped == 0) 0L else (0xFFFFFFFFL shl (32 - clamped)) and 0xFFFFFFFFL
            return "${(mask ushr 24) and 0xFF}.${(mask ushr 16) and 0xFF}.${(mask ushr 8) and 0xFF}.${mask and 0xFF}"
        }
    }
}
