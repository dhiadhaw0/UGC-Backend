package com.yougc.service;

import com.yougc.enums.CreativeRole;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Compose une équipe à partir de candidats déjà filtrés (disponibles, bon palier) et triés (meilleur d'abord).
 * Algorithme pur, sans accès base : pour chaque poste, on prend le meilleur candidat non encore choisi dont le
 * tarif laisse assez de budget pour pourvoir les postes restants au plus bas prix.
 */
@Component
public class TeamBuilderService {

    public record Candidate(UUID creatorId, BigDecimal rate) {
    }

    public record Pick(UUID creatorId, CreativeRole role, BigDecimal rate) {
    }

    /**
     * @param slots      postes à pourvoir (un rôle par personne, ex. MODEL deux fois)
     * @param candidates candidats par rôle, triés du meilleur au moins bon
     * @param budget     budget maximal de l'équipe
     * @return l'équipe, ou vide si un poste ne peut pas être pourvu dans le budget
     */
    public Optional<List<Pick>> build(List<CreativeRole> slots, Map<CreativeRole, List<Candidate>> candidates,
                                      BigDecimal budget) {
        List<Pick> picks = new ArrayList<>();
        Set<UUID> chosen = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;

        for (int i = 0; i < slots.size(); i++) {
            CreativeRole role = slots.get(i);
            List<CreativeRole> remaining = slots.subList(i + 1, slots.size());
            Candidate selected = null;
            for (Candidate c : candidates.getOrDefault(role, List.of())) {
                if (chosen.contains(c.creatorId())) {
                    continue;
                }
                Set<UUID> taken = new HashSet<>(chosen);
                taken.add(c.creatorId());
                Optional<BigDecimal> reserve = cheapestCompletion(remaining, candidates, taken);
                if (reserve.isEmpty()) {
                    continue; // choisir ce candidat empêcherait de pourvoir un poste suivant
                }
                if (total.add(c.rate()).add(reserve.get()).compareTo(budget) <= 0) {
                    selected = c;
                    break;
                }
            }
            if (selected == null) {
                return Optional.empty();
            }
            chosen.add(selected.creatorId());
            total = total.add(selected.rate());
            picks.add(new Pick(selected.creatorId(), role, selected.rate()));
        }
        return Optional.of(picks);
    }

    /** Coût minimal pour pourvoir les postes restants (chaque personne ne peut occuper qu'un poste). */
    private Optional<BigDecimal> cheapestCompletion(List<CreativeRole> remaining,
                                                    Map<CreativeRole, List<Candidate>> candidates, Set<UUID> taken) {
        BigDecimal sum = BigDecimal.ZERO;
        Set<UUID> used = new HashSet<>(taken);
        for (CreativeRole role : remaining) {
            Candidate cheapest = null;
            for (Candidate c : candidates.getOrDefault(role, List.of())) {
                if (used.contains(c.creatorId())) {
                    continue;
                }
                if (cheapest == null || c.rate().compareTo(cheapest.rate()) < 0) {
                    cheapest = c;
                }
            }
            if (cheapest == null) {
                return Optional.empty();
            }
            used.add(cheapest.creatorId());
            sum = sum.add(cheapest.rate());
        }
        return Optional.of(sum);
    }
}
