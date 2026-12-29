@ApplicationModule(allowedDependencies = { "common", "auth :: api", "space :: api", "cameracount :: api", "audit :: api", "events :: api",
        "allocation :: api", "settings :: api", "academic :: api" })
package ar.edu.utn.frc.siga.occupancy;

import org.springframework.modulith.ApplicationModule;
