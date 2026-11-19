package com.yougc.service;

import com.yougc.enums.CreativeRole;
import com.yougc.service.TeamBuilderService.Candidate;
import com.yougc.service.TeamBuilderService.Pick;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TeamBuilderServiceTest {

    private final TeamBuilderService builder = new TeamBuilderService();

    private static Candidate c(UUID id, int rate) {
        return new Candidate(id, BigDecimal.valueOf(rate));
    }

    private static final UUID P1 = UUID.randomUUID();
    private static final UUID P2 = UUID.randomUUID();
    private static final UUID M1 = UUID.randomUUID();
    private static final UUID M2 = UUID.randomUUID();
    private static final UUID M3 = UUID.randomUUID();

    private static BigDecimal total(List<Pick> picks) {
        return picks.stream().map(Pick::rate).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void picksTheBestRankedCandidateOfEachSlotWhenTheBudgetAllowsIt() {
        // P2 est mieux classé que P1 (ordre de la liste = meilleur d'abord), M2 que M3
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MODEL),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(P2, 500), c(P1, 300)),
                        CreativeRole.MODEL, List.of(c(M2, 400), c(M3, 100))),
                BigDecimal.valueOf(10_000));

        assertThat(team).isPresent();
        assertThat(team.get()).extracting(Pick::creatorId).containsExactly(P2, M2);
        assertThat(total(team.get())).isEqualByComparingTo("900");
    }

    @Test
    void fallsBackToCheaperCandidatesToStayWithinTheBudget() {
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MODEL),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(P2, 500), c(P1, 300)),
                        CreativeRole.MODEL, List.of(c(M2, 400), c(M3, 100))),
                BigDecimal.valueOf(700));

        assertThat(team).isPresent();
        assertThat(total(team.get())).isLessThanOrEqualTo(BigDecimal.valueOf(700));
        // 500 + 400 > 700 ; 500 + 100 = 600 est possible et garde le meilleur photographe
        assertThat(team.get()).extracting(Pick::creatorId).containsExactly(P2, M3);
    }

    @Test
    void reservesBudgetForTheRemainingSlots() {
        // Si le premier poste prenait P2 (500) il ne resterait que 100 pour le second, qui coûte au moins 100 : OK.
        // Avec un budget de 599 le même choix laisserait 99 < 100 : l'algorithme doit choisir P1 (300).
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MODEL),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(P2, 500), c(P1, 300)),
                        CreativeRole.MODEL, List.of(c(M2, 400), c(M3, 100))),
                BigDecimal.valueOf(599));

        assertThat(team).isPresent();
        assertThat(team.get().get(0).creatorId()).isEqualTo(P1);
        assertThat(total(team.get())).isLessThanOrEqualTo(BigDecimal.valueOf(599));
    }

    @Test
    void returnsEmptyWhenEvenTheCheapestTeamExceedsTheBudget() {
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MODEL),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(P1, 300)), CreativeRole.MODEL, List.of(c(M3, 100))),
                BigDecimal.valueOf(399));

        assertThat(team).isEmpty();
    }

    @Test
    void budgetIsInclusive() {
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MODEL),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(P1, 300)), CreativeRole.MODEL, List.of(c(M3, 100))),
                BigDecimal.valueOf(400));

        assertThat(team).isPresent();
    }

    @Test
    void returnsEmptyWhenARoleHasNoCandidate() {
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MUA),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(P1, 300))),
                BigDecimal.valueOf(10_000));

        assertThat(team).isEmpty();
    }

    @Test
    void aCreatorFillsAtMostOneSlot() {
        // M1 est le seul candidat des deux postes MODEL : une seule personne ne peut pas en occuper deux
        Optional<List<Pick>> one = builder.build(
                List.of(CreativeRole.MODEL, CreativeRole.MODEL),
                Map.of(CreativeRole.MODEL, List.of(c(M1, 100))), BigDecimal.valueOf(10_000));
        assertThat(one).isEmpty();

        Optional<List<Pick>> two = builder.build(
                List.of(CreativeRole.MODEL, CreativeRole.MODEL),
                Map.of(CreativeRole.MODEL, List.of(c(M1, 100), c(M2, 200))), BigDecimal.valueOf(10_000));
        assertThat(two).isPresent();
        assertThat(two.get()).extracting(Pick::creatorId).containsExactly(M1, M2).doesNotHaveDuplicates();
    }

    @Test
    void aCreatorOfferingTwoRolesIsNotUsedTwice() {
        // M1 est candidat photographe ET modèle ; il ne doit apparaître qu'une fois dans l'équipe
        Optional<List<Pick>> team = builder.build(
                List.of(CreativeRole.PHOTOGRAPHER, CreativeRole.MODEL),
                Map.of(CreativeRole.PHOTOGRAPHER, List.of(c(M1, 100)),
                        CreativeRole.MODEL, List.of(c(M1, 100), c(M2, 150))),
                BigDecimal.valueOf(10_000));

        assertThat(team).isPresent();
        assertThat(team.get()).extracting(Pick::creatorId).containsExactly(M1, M2);
    }

    @Test
    void emptySlotListGivesAnEmptyTeam() {
        Optional<List<Pick>> team = builder.build(List.of(), Map.of(), BigDecimal.TEN);

        assertThat(team).contains(List.of());
    }
}
