package ar.edu.utn.frc.siga.occupancy.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.random.RandomGenerator;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OccupancyProperties.class)
class OccupancyConfiguration {

    @Bean
    RandomGenerator measurementRandom() {
        return RandomGenerator.of("L64X128MixRandom");
    }
}
