package com.joako601.repopulse.github.adapters.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

/** Catalog reads; writes are SQL upserts in {@link CatalogPersistenceAdapter}. */
interface InstallationJpaRepository extends JpaRepository<InstallationEntity, Long> {
}
