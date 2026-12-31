package com.gtranca.online.contracts

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

class ClientAddressTest {
    // §18.2 limite de taxa por endereco
    @Test
    fun `IPv4 e textos sem dois-pontos ficam como estao`() {
        rateLimitAddress("203.0.113.7") shouldBe "203.0.113.7"
        rateLimitAddress("::ffff:203.0.113.7") shouldBe "203.0.113.7"
        rateLimitAddress("localhost") shouldBe "localhost"
        rateLimitAddress("nao:e:endereco") shouldBe "nao:e:endereco"
    }

    // §18.2 trocar o final do IPv6 nao escapa do limite
    @Test
    fun `IPv6 vale pelo bloco 64`() {
        rateLimitAddress("2001:db8:1:2::1") shouldBe "2001:0db8:0001:0002::/64"
        rateLimitAddress("2001:db8:1:2:aaaa:bbbb:cccc:dddd") shouldBe rateLimitAddress("2001:db8:1:2::1")
        rateLimitAddress("2001:db8:1:3::1") shouldNotBe rateLimitAddress("2001:db8:1:2::1")
    }
}
