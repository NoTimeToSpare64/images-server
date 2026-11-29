package com.example.imageserver.image;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ImageRepository extends JpaRepository<Image, UUID>, JpaSpecificationExecutor<Image> {

    @EntityGraph(attributePaths = {"characters", "tags"})
    Optional<Image> findWithDetailsById(UUID id);

    /** For duplicate detection. */
    Optional<Image> findFirstBySha256AndIdNot(String sha256, UUID excludeId);

    Optional<Image> findFirstBySha256(String sha256);

    /** Images that don't have thumbnails/dimensions yet (e.g. from before this feature). */
    @Query("select i.id from Image i where i.thumbnailKey is null order by i.id")
    List<UUID> findIdsNeedingProcessing(Pageable limit);

    /**
     * Processed images that lack the WebP (when {@code webp}) or AVIF (when {@code avif}) versions,
     * e.g. because they were uploaded before an encoder was available.
     */
    @Query("""
            select i.id from Image i
            where i.thumbnailKey is not null
              and ((:webp = true and (i.thumbnailWebpKey is null or i.mediumWebpKey is null))
                or (:avif = true and (i.thumbnailAvifKey is null or i.mediumAvifKey is null)))
            order by i.id""")
    List<UUID> findIdsMissingModernVariants(boolean webp, boolean avif);
}
