package com.joako601.repopulse.github.adapters.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Catalog reads; writes are SQL upserts in {@link CatalogPersistenceAdapter}. */
interface PullRequestJpaRepository extends JpaRepository<PullRequestEntity, Long> {

    Optional<PullRequestEntity> findByRepositoryIdAndNumber(Long repositoryId, Integer number);
}
