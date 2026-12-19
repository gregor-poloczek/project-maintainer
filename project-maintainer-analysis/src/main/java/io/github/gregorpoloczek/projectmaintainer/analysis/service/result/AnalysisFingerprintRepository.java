package io.github.gregorpoloczek.projectmaintainer.analysis.service.result;

import io.github.gregorpoloczek.projectmaintainer.core.common.repository.GenericProjectRelatableRepository;
import org.springframework.stereotype.Repository;

/**
 * Holds the fingerprint of the latest analysis of each project.
 */
@Repository
public class AnalysisFingerprintRepository extends GenericProjectRelatableRepository<AnalysisFingerprint> {
}
