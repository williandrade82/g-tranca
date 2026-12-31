package com.gtranca.online.contracts

import java.net.Inet6Address
import java.net.InetAddress

/**
 * §18.2: chave do limite de taxa para o endereco [ip]. Em IPv6 vale o bloco /64 (o que um provedor entrega a uma casa
 * ou celular): pelo endereco inteiro, bastaria trocar o final a cada pedido para nunca chegar ao limite.
 */
fun rateLimitAddress(ip: String): String {
    // Sem ':' nao e IPv6; e so com ':' o getByName nunca consulta o DNS.
    if (':' !in ip) return ip
    val address = runCatching { InetAddress.getByName(ip) }.getOrNull() ?: return ip
    if (address !is Inet6Address) return address.hostAddress // IPv4 escrito como ::ffff:a.b.c.d
    return address.address.take(8).chunked(2).joinToString(":", postfix = "::/64") { (hi, lo) -> "%02x%02x".format(hi, lo) }
}
