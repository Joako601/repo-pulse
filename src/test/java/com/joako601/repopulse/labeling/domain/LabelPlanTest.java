package com.joako601.repopulse.labeling.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class LabelPlanTest {

    @Test
    void addsMissingDesiredLabels() {
        var plan = LabelPlan.reconcile(List.of(), List.of(CommitType.FEAT.label(), SizeLabel.S.label()));

        assertThat(plan.toAdd()).extracting(LabelDefinition::name).containsExactly("type/feat", "size/S");
        assertThat(plan.toRemove()).isEmpty();
    }

    @Test
    void replacesPreviousSizeLabel() {
        var plan = LabelPlan.reconcile(List.of("type/feat", "size/S"), List.of(CommitType.FEAT.label(), SizeLabel.M.label()));

        assertThat(plan.toAdd()).extracting(LabelDefinition::name).containsExactly("size/M");
        assertThat(plan.toRemove()).containsExactly("size/S");
    }

    @Test
    void replacesTypeAndDropsBreakingWhenTitleChanges() {
        var plan = LabelPlan.reconcile(List.of("type/feat", "breaking-change", "size/XS"),
                List.of(CommitType.FIX.label(), SizeLabel.XS.label()));

        assertThat(plan.toAdd()).extracting(LabelDefinition::name).containsExactly("type/fix");
        assertThat(plan.toRemove()).containsExactlyInAnyOrder("type/feat", "breaking-change");
    }

    @Test
    void neverTouchesUserLabels() {
        var plan = LabelPlan.reconcile(List.of("bug", "needs-review", "type/unknown", "size-ish"),
                List.of(SizeLabel.XS.label()));

        assertThat(plan.toRemove()).isEmpty();
    }

    @Test
    void comparesNamesCaseInsensitively() {
        var plan = LabelPlan.reconcile(List.of("Size/m", "TYPE/FEAT"), List.of(CommitType.FEAT.label(), SizeLabel.M.label()));

        assertThat(plan.isEmpty()).isTrue();
    }

    @Test
    void isIdempotent() {
        var desired = List.of(CommitType.DOCS.label(), SizeLabel.XL.label());

        assertThat(LabelPlan.reconcile(List.of("docs", "type/docs", "size/XL"), desired).isEmpty()).isTrue();
    }

    @Test
    void everyManagedLabelHasAValidDefinition() {
        assertThat(ManagedLabels.all())
                .hasSize(CommitType.values().length + SizeLabel.values().length + 1)
                .extracting(LabelDefinition::key)
                .doesNotHaveDuplicates();
    }
}
