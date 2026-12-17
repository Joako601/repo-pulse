/**
 * Ingestion: receives GitHub webhooks, verifies their signature, stores them in the inbox and
 * translates them into domain events. Other modules only see the {@code events} named interface.
 */
@ApplicationModule(displayName = "Ingestion", allowedDependencies = "shared")
package com.joako601.repopulse.ingestion;

import org.springframework.modulith.ApplicationModule;
