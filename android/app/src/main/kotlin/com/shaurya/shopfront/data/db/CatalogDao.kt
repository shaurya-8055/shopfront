package com.shaurya.shopfront.data.db

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

// Display rule (includeHidden = false): hide the product if it, or its category, is hidden,
// deleted or missing. Photos count only if they and their product are live (C8).
private const val VISIBLE = "p.deleted = 0 AND (:includeHidden = 1 OR (p.is_hidden = 0 AND EXISTS " +
    "(SELECT 1 FROM category c WHERE c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0)))"
private const val COVER = "p.*, ph.sha_thumb AS cover_thumb, ph.sha_medium AS cover_medium FROM product p " +
    "LEFT JOIN photo ph ON ph.id = (SELECT id FROM photo WHERE product_id = p.id AND deleted = 0 " +
    "ORDER BY position, created_at LIMIT 1)"
// Same predicates and order as the website (server/internal/store/public.go). Rs 0 is out of every price filter.
private const val FILTER = "(:filter = 'ALL' OR (:filter = 'OFFER' AND p.price_paise > 0 AND p.mrp_paise IS NOT NULL " +
    "AND p.mrp_paise > p.price_paise) OR (:filter = 'U10' AND p.price_paise > 0 AND p.price_paise < 1000) " +
    "OR (:filter = 'R10_50' AND p.price_paise BETWEEN 1000 AND 5000) OR (:filter = 'O50' AND p.price_paise > 5000))"
private const val ORDER = "CASE WHEN :sort = 'RECOMMENDED' THEN 0 ELSE p.price_paise = 0 END, " +
    "CASE WHEN :sort = 'PRICE_ASC' THEN p.price_paise END, " +
    "CASE WHEN :sort = 'PRICE_DESC' THEN p.price_paise END DESC, p.name_en, p.id"

@Dao
abstract class CatalogDao {
    @Upsert abstract suspend fun upsertCategories(rows: List<CategoryEntity>)
    @Upsert abstract suspend fun upsertProducts(rows: List<ProductEntity>)
    @Upsert abstract suspend fun upsertPhotos(rows: List<PhotoEntity>)

    @Query("DELETE FROM product WHERE id IN (:ids)") abstract suspend fun deleteProducts(ids: List<String>)
    @Query("DELETE FROM category WHERE id IN (:ids)") abstract suspend fun deleteCategories(ids: List<String>)
    @Query("DELETE FROM photo WHERE id IN (:ids)") abstract suspend fun deletePhotos(ids: List<String>)

    // local seq of a row (tombstones included), so the feed never overwrites newer local data
    @Query("SELECT seq FROM category WHERE id = :id") abstract suspend fun categorySeq(id: String): Long?
    @Query("SELECT seq FROM product WHERE id = :id") abstract suspend fun productSeq(id: String): Long?
    @Query("SELECT seq FROM photo WHERE id = :id") abstract suspend fun photoSeq(id: String): Long?

    @Query("SELECT $COVER WHERE $VISIBLE AND (:categoryId IS NULL OR p.category_id = :categoryId) " +
        "ORDER BY p.name_en, p.id")
    abstract fun pagingProducts(categoryId: String?, includeHidden: Boolean): PagingSource<Int, ProductWithCover>

    @Query("SELECT $COVER JOIN product_fts f ON f.rowid = p.rowid WHERE product_fts MATCH :ftsQuery AND $VISIBLE " +
        "ORDER BY p.name_en, p.id")
    abstract fun search(ftsQuery: String, includeHidden: Boolean): Flow<List<ProductWithCover>>

    @Query("SELECT $COVER WHERE $VISIBLE AND (:categoryId IS NULL OR p.category_id = :categoryId) AND $FILTER ORDER BY $ORDER")
    abstract fun displayProducts(categoryId: String?, filter: String, sort: String, includeHidden: Boolean): PagingSource<Int, ProductWithCover>

    @Query("SELECT $COVER JOIN product_fts f ON f.rowid = p.rowid WHERE product_fts MATCH :ftsQuery AND $VISIBLE " +
        "AND (:categoryId IS NULL OR p.category_id = :categoryId) AND $FILTER ORDER BY $ORDER")
    abstract fun displaySearch(ftsQuery: String, categoryId: String?, filter: String, sort: String, includeHidden: Boolean): Flow<List<ProductWithCover>>

    @Query("SELECT COUNT(*) FROM product p WHERE $VISIBLE AND (:categoryId IS NULL OR p.category_id = :categoryId) AND $FILTER")
    abstract fun displayCount(categoryId: String?, filter: String, includeHidden: Boolean): Flow<Int>

    @Query("SELECT p.category_id AS category_id, COUNT(*) AS count FROM product p WHERE $VISIBLE GROUP BY p.category_id")
    abstract fun categoryCounts(includeHidden: Boolean): Flow<List<CategoryCount>>

    @Query("SELECT * FROM product WHERE id = :id AND deleted = 0")
    protected abstract fun liveProduct(id: String): Flow<ProductEntity?>

    @Query("SELECT ph.* FROM photo ph JOIN product p ON p.id = ph.product_id AND p.deleted = 0 " +
        "WHERE ph.product_id = :id AND ph.deleted = 0 ORDER BY ph.position")
    protected abstract fun livePhotos(id: String): Flow<List<PhotoEntity>>

    fun product(id: String): Flow<ProductWithPhotos?> =
        combine(liveProduct(id), livePhotos(id)) { p, photos -> p?.let { ProductWithPhotos(it, photos) } }

    @Query("SELECT p.* FROM product p WHERE p.barcode = :code AND $VISIBLE LIMIT 1")
    abstract suspend fun byBarcode(code: String, includeHidden: Boolean): ProductEntity?

    @Query("SELECT * FROM category WHERE deleted = 0 AND (:includeHidden = 1 OR is_hidden = 0) " +
        "ORDER BY sort_order, name_en COLLATE NOCASE")
    abstract fun categories(includeHidden: Boolean): Flow<List<CategoryEntity>>

    @Query("SELECT $COVER WHERE p.deleted = 0 AND p.is_hidden = 0 AND EXISTS (SELECT 1 FROM category c " +
        "WHERE c.id = p.category_id AND c.deleted = 0 AND c.is_hidden = 0) AND p.is_featured = 1 " +
        "ORDER BY p.name_en, p.id")
    abstract fun featured(): Flow<List<ProductWithCover>>

    /** Idle slideshow: products that have a photo, featured first. */
    @Query("SELECT $COVER WHERE $VISIBLE AND ph.id IS NOT NULL ORDER BY p.is_featured DESC, p.name_en, p.id LIMIT :limit")
    abstract fun slideshow(limit: Int, includeHidden: Boolean): Flow<List<ProductWithCover>>

    @Query("SELECT ph.sha_thumb, ph.sha_medium FROM photo ph JOIN product p ON p.id = ph.product_id " +
        "WHERE ph.deleted = 0 AND p.deleted = 0")
    abstract suspend fun allPhotoShas(): List<PhotoShas>

    @Query("SELECT MAX(sort_order) FROM category") abstract suspend fun maxCategorySort(): Int?
    @Query("SELECT * FROM category WHERE id = :id") abstract suspend fun categoryById(id: String): CategoryEntity?
    @Query("SELECT * FROM product WHERE id = :id") abstract suspend fun productById(id: String): ProductEntity?
    @Query("SELECT COUNT(*) FROM photo WHERE product_id = :productId AND deleted = 0") abstract suspend fun livePhotoCount(productId: String): Int
    @Query("SELECT position FROM photo WHERE product_id = :productId AND deleted = 0") abstract suspend fun livePhotoPositions(productId: String): List<Int>
    @Query("SELECT * FROM photo WHERE id = :id") abstract suspend fun photoById(id: String): PhotoEntity?
    @Query("DELETE FROM photo WHERE product_id = :productId") abstract suspend fun deletePhotosOf(productId: String)
}
