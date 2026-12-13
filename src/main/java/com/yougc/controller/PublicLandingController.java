package com.yougc.controller;

import com.yougc.dto.TestimonialDtos.PublicStatsView;
import com.yougc.dto.TestimonialDtos.TestimonialAdminView;
import com.yougc.dto.TestimonialDtos.TestimonialRequest;
import com.yougc.dto.TestimonialDtos.TestimonialView;
import com.yougc.security.CurrentUser;
import com.yougc.service.PublicStatsService;
import com.yougc.service.TestimonialService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Accueil public : chiffres de confiance et témoignages (lecture sans connexion) ; saisie des témoignages par l'admin. */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "content")
public class PublicLandingController {

    private final PublicStatsService stats;
    private final TestimonialService testimonials;

    public PublicLandingController(PublicStatsService stats, TestimonialService testimonials) {
        this.stats = stats;
        this.testimonials = testimonials;
    }

    @GetMapping("/content/stats")
    @Operation(summary = "Chiffres de confiance de l'accueil (public) : créateurs vérifiés, projets livrés, fonds passés par le séquestre par devise ; une valeur à zéro est omise")
    public PublicStatsView publicStats() {
        return stats.stats();
    }

    @GetMapping("/content/testimonials")
    @Operation(summary = "Témoignages publiés (public) : langue demandée ou, à défaut, français ; 6 au plus")
    public List<TestimonialView> publicTestimonials(@RequestParam(required = false) String language) {
        return testimonials.publicList(language);
    }

    @GetMapping("/admin/content/testimonials")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Tous les témoignages, publiés ou non")
    public List<TestimonialAdminView> adminTestimonials() {
        return testimonials.adminList();
    }

    @PostMapping("/admin/content/testimonials")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Crée un témoignage (422 TESTIMONIAL_CONSENT_REQUIRED si publié sans accord confirmé ; 422 TESTIMONIAL_PHOTO_INVALID si la photo n'est pas un lien https)")
    public TestimonialAdminView createTestimonial(@Valid @RequestBody TestimonialRequest request) {
        return testimonials.create(CurrentUser.id(), request);
    }

    @PutMapping("/admin/content/testimonials/{testimonialId}")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Modifie un témoignage (la langue ne change pas)")
    public TestimonialAdminView updateTestimonial(@PathVariable UUID testimonialId,
                                                  @Valid @RequestBody TestimonialRequest request) {
        return testimonials.update(CurrentUser.id(), testimonialId, request);
    }

    @DeleteMapping("/admin/content/testimonials/{testimonialId}")
    @PreAuthorize("hasRole('ADMIN')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Supprime un témoignage")
    public void deleteTestimonial(@PathVariable UUID testimonialId) {
        testimonials.delete(CurrentUser.id(), testimonialId);
    }
}
