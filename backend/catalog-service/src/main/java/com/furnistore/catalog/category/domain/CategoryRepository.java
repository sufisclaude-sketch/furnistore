package com.furnistore.catalog.category.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID> {

    Optional<Category> findByCode(String code);

    List<Category> findAllByOrderByDepthAscSortOrderAscNameEnAsc();

    List<Category> findByIdIn(Collection<UUID> ids);

    @Query("select max(c.depth) from Category c where c.path like concat(:path, '%')")
    int maxDepthWithin(@Param("path") String path);

    /** Re-roots a subtree after a move: replaces the path prefix and shifts the depth of every descendant. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Category c set c.path = concat(:newPrefix, substring(c.path, length(:oldPrefix) + 1)),
                c.depth = c.depth + :depthShift, c.version = c.version + 1
            where c.path like concat(:oldPrefix, '%') and c.path <> :oldPrefix""")
    int moveDescendants(@Param("oldPrefix") String oldPrefix, @Param("newPrefix") String newPrefix,
                        @Param("depthShift") int depthShift);
}
