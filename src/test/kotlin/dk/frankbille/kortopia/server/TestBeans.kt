package dk.frankbille.kortopia.server

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Primary

@Configuration
class TestBeans {

    @Bean
    @Primary
    fun testClock() = TestClock()
}
