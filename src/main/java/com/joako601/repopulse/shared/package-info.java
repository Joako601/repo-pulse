/**
 * Shared kernel: small, stable building blocks used by every module (time source, value types
 * that appear in cross-module events, common web error handling). Depends on no other module.
 */
@ApplicationModule(displayName = "Shared", allowedDependencies = {})
package com.joako601.repopulse.shared;

import org.springframework.modulith.ApplicationModule;
