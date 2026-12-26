package com.tomato.live.repository;

import com.tomato.live.domain.Rider;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RiderRepository extends JpaRepository<Rider, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Rider r where r.id = :id")
    Optional<Rider> findByIdForUpdate(@Param("id") String id);

    @Query("""
            select r from Rider r
            where r.lastSeenAt >= :onlineSince
              and r.lat between :minLat and :maxLat
              and r.lng between :minLng and :maxLng
            """)
    List<Rider> findOnlineInBounds(
            @Param("onlineSince") Instant onlineSince,
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLng") double minLng,
            @Param("maxLng") double maxLng);
}
