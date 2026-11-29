package com.example.imageserver.tag;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TagRepository extends JpaRepository<Tag, UUID> {

    List<Tag> findByNameIn(Collection<String> names);

    /** Tags with their image count, most used first. */
    @Query("""
            select new com.example.imageserver.tag.TagResponse(t.name, count(i))
            from Image i join i.tags t
            where :search is null or t.name like concat('%', :search, '%')
            group by t.name
            order by count(i) desc, t.name asc""")
    List<TagResponse> findWithCounts(String search, Pageable limit);

    /** Deletes tags that are no longer used by any image. */
    @Modifying
    @Query(value = "delete from tags where not exists (select 1 from image_tags it where it.tag_id = tags.id)",
            nativeQuery = true)
    int deleteUnused();
}
