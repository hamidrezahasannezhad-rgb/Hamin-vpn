package com.v2ray.ang.contracts

import android.app.Service
import android.net.Network

interface ServiceControl {
    /**
     * Gets the service instance.
     * @return The service instance.
     */
    fun getService(): Service

    /**
     * Starts the service.
     */
    fun startService()

    /**
     * Stops the service.
     */
    fun stopService()

    /**
     * Stops the service for [reason]. A manual stop closes the tunnel; an unexpected loss is handled by the
     * owning service so that a VPN interface stays up during bounded recovery. Modes without a tunnel ignore
     * the distinction and keep [stopService].
     */
    fun stopService(reason: com.v2ray.ang.core.StopReason) = stopService()

    /**
     * Protects the VPN socket.
     * @param socket The socket to protect.
     * @return True if the socket is protected, false otherwise.
     */
    fun vpnProtect(socket: Int): Boolean

    /**
     * Declares the networks the tunnel runs on top of.
     * Only meaningful for the VPN service, the other run modes have no interface to report.
     *
     * @param networks The upstream networks, null to let the system pick.
     * @return True if the networks were accepted.
     */
    fun setUnderlyingNetworks(networks: Array<Network>?): Boolean = false
}
