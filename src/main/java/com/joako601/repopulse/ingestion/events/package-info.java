/**
 * Public contract of the ingestion module: domain events published once a webhook delivery has
 * been accepted and translated. Consumers react to these with {@code @ApplicationModuleListener}.
 */
@NamedInterface("events")
package com.joako601.repopulse.ingestion.events;

import org.springframework.modulith.NamedInterface;
