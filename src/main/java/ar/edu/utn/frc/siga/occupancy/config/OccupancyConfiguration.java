package ar.edu.utn.frc.siga.occupancy.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OccupancyProperties.class)
class OccupancyConfiguration {}
