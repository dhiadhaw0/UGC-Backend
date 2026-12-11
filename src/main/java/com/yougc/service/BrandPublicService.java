package com.yougc.service;

import com.yougc.dto.BrandPublicDtos.BrandPublicView;
import com.yougc.dto.BrandPublicDtos.BrandStatsView;
import com.yougc.entity.Brand;
import com.yougc.enums.BookingStatus;
import com.yougc.enums.JobStatus;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.BookingRepository;
import com.yougc.repository.BrandRepository;
import com.yougc.repository.BrandStatsRepository;
import com.yougc.repository.JobPostRepository;
import com.yougc.repository.ReviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

/**
 * Page publique d'une marque. La note, les missions et le délai de paiement sont lus dans les données du serveur ;
 * le délai de paiement court de la création de la réservation à son encaissement (séquestre).
 */
@Service
public class BrandPublicService {

    private final BrandRepository brands;
    private final ReviewRepository reviews;
    private final JobPostRepository jobs;
    private final BookingRepository bookings;
    private final BrandStatsRepository stats;

    public BrandPublicService(BrandRepository brands, ReviewRepository reviews, JobPostRepository jobs,
                              BookingRepository bookings, BrandStatsRepository stats) {
        this.brands = brands;
        this.reviews = reviews;
        this.jobs = jobs;
        this.bookings = bookings;
        this.stats = stats;
    }

    @Transactional(readOnly = true)
    public BrandPublicView view(UUID brandId) {
        Brand brand = brands.findById(brandId).orElseThrow(() -> new ResourceNotFoundException("brand", brandId));
        int ratingCount = (int) reviews.countByRevieweeId(brand.getUserId());
        BigDecimal rating = ratingCount == 0 ? BigDecimal.ZERO
                : BigDecimal.valueOf(reviews.averageRatingOf(brand.getUserId())).setScale(2, RoundingMode.HALF_UP);
        int paid = (int) stats.countPaidBookings(brandId);
        Double seconds = stats.averagePaymentSeconds(brandId);
        Integer hours = paid == 0 || seconds == null ? null : (int) Math.round(seconds / 3600.0);
        BrandStatsView figures = new BrandStatsView(
                (int) jobs.countByBrandIdAndStatusIn(brandId, List.of(JobStatus.OPEN, JobStatus.CLOSED, JobStatus.FILLED)),
                (int) jobs.countByBrandIdAndStatusIn(brandId, List.of(JobStatus.FILLED)),
                (int) bookings.countByBrandIdAndStatus(brandId, BookingStatus.COMPLETED), paid, hours);
        return new BrandPublicView(brand.getId(), brand.getCompanyName(), brand.getIndustry(), brand.getWebsite(),
                brand.getDescription(), brand.getLogoUrl(), brand.getLocation(), rating, ratingCount, figures);
    }
}
