package com.example.imageserver.character;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.UUID;

public interface CharacterRepository extends JpaRepository<Character, UUID> {

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);

    /**
     * Characters whose name or one of whose aliases contains the pattern (already lower case,
     * with % wildcards and LIKE special characters escaped with a backslash).
     */
    @Query(value = """
            select c from Character c
            where lower(c.name) like :pattern escape '\\'
               or exists (select 1 from Character c2 join c2.aliases a
                          where c2 = c and lower(a) like :pattern escape '\\')""",
            countQuery = """
            select count(c) from Character c
            where lower(c.name) like :pattern escape '\\'
               or exists (select 1 from Character c2 join c2.aliases a
                          where c2 = c and lower(a) like :pattern escape '\\')""")
    Page<Character> search(String pattern, Pageable pageable);

    @Query("select count(i) from Image i join i.characters c where c.id = :characterId")
    long countImages(UUID characterId);
}
