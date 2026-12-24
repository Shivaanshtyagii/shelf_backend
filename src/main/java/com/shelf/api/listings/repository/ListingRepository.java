package com.shelf.api.listings.repository;

import com.shelf.api.listings.api.Listing.Scope;
import com.shelf.api.listings.api.Listing.Status;
import com.shelf.api.listings.api.Listing;
import com.shelf.api.listings.api.ListingResponse;
import com.shelf.api.listings.api.MarketplaceItem;
import com.shelf.api.listings.api.LibraryCounts;
import com.shelf.api.listings.api.ListingPageResponse.MaterialFilters;
import com.shelf.api.listings.api.ListingPageResponse.College;
import com.shelf.api.listings.api.ListingPageResponse.ExploreFilters;
import com.shelf.api.listings.domain.ListingSearch;
import org.springframework.core.convert.support.DefaultConversionService;
import org.springframework.jdbc.core.SimplePropertyRowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import java.sql.Array;
import java.sql.SQLException;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import com.shelf.api.listings.api.ListingPageResponse.Metrics;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ListingRepository {
    private static final SimplePropertyRowMapper<Listing> LISTING = listingMapper(Listing.class);
    private static final SimplePropertyRowMapper<ListingResponse> RESPONSE = listingMapper(ListingResponse.class);

    private static <T> SimplePropertyRowMapper<T> listingMapper(Class<T> type) {
        var conversions = new DefaultConversionService();
        conversions.addConverter(Array.class, String[].class, array -> {
            try {
                return (String[]) array.getArray();
            } catch (SQLException error) {
                throw new IllegalStateException("Cannot read listing topics", error);
            }
        });
        return new SimplePropertyRowMapper<>(type, conversions);
    }

    private static final String COLUMNS = """
            id, owner_id, scope, institution_id, title, description, subject, price_minor, asset_id, status, revision, published_at, pickup_location, pickup_place_id, extra_photo_count, material_type, semester, item_condition, branch, custom_material_type, marketplace_item_code, brand_model, sale_type, exam_name, topics
            """;
    private final JdbcClient db;

    ListingRepository(JdbcClient db) { this.db = db; }

    // Build cascading options across all published pages, including custom topics.
    public ExploreFilters exploreFilters(String exam, String subject, String examGroup) {
        return db.sql("""
                with published as (
                    select exam_name, subject, topics from listings.listing
                    where scope = 'EXPLORE' and status = 'APPROVED'
                      and (:group = '' or exam_name = :group or exam_name like :groupPrefix)
                ), by_exam as (
                    select subject, topics from published
                    where :exam = '' or lower(exam_name) = lower(:exam)
                )
                select array(select min(exam_name) from published where exam_name is not null
                             group by lower(exam_name) order by lower(exam_name)),
                       array(select min(subject) from by_exam group by lower(subject) order by lower(subject)),
                       array(select min(topic) from by_exam cross join lateral unnest(topics) topic
                             where :subject = '' or lower(subject) = lower(:subject)
                             group by lower(topic) order by lower(topic))
                """).param("exam", exam).param("subject", subject)
                .param("group", examGroup).param("groupPrefix", examGroup + " %")
                .query((rs, row) -> new ExploreFilters(List.of((String[]) rs.getArray(1).getArray()),
                        List.of((String[]) rs.getArray(2).getArray()), List.of((String[]) rs.getArray(3).getArray()))).single();
    }

    private static String searchVector(Scope scope) {
        return scope == Scope.EXPLORE
                ? "listings.explore_search(search_document, exam_name, topics, material_type, custom_material_type)"
                : "search_document";
    }

    public List<Listing> discover(Scope scope, UUID institution, ListingSearch query) {
        var order = switch (query.sort()) {
            case PRICE_LOW -> "price_minor, published_at desc, id";
            case PRICE_HIGH -> "price_minor desc, published_at desc, id";
            case NEWEST -> "published_at desc, id";
            case RELEVANCE -> scope == Scope.CAMPUS_MARKETPLACE ? """
                    word_similarity(lower(:term), lower(title)) desc,
                    word_similarity(lower(:term), lower(concat_ws(' ', category, subcategory, item, brand_model))) desc,
                    published_at desc, id
                    """ : """
                    ts_rank(%s, websearch_to_tsquery('simple', :term)) desc,
                    similarity(title, :term) desc, published_at desc, id
                    """.formatted(searchVector(scope));
        };
        return discoveryQuery("select " + COLUMNS, " order by " + order + " limit :limit offset :offset", scope, institution, query)
                .param("limit", query.size()).param("offset", (long) query.page() * query.size())
                .query(LISTING).list();
    }

    public long countDiscovery(Scope scope, UUID institution, ListingSearch query) {
        return discoveryQuery("select count(*)", "", scope, institution, query).query(Long.class).single();
    }

    private JdbcClient.StatementSpec discoveryQuery(String select, String suffix, Scope scope, UUID institution, ListingSearch query) {
        var term = query.q().strip();
        var subject = query.subject().strip().toLowerCase(Locale.ROOT);
        if (scope == Scope.CAMPUS_MARKETPLACE) return marketplaceQuery(select, suffix, institution, query);
        return db.sql(select + " " + """
                from listings.listing
                where status = 'APPROVED' and scope = :scope
                  and (cast(:institution as uuid) is null or institution_id = :institution)
                  and (cast(:kind as varchar) is null or material_type = :kind)
                  and (:branch = '' or lower(branch) = lower(:branch))
                  and (cast(:semester as integer) is null or semester = :semester)
                  and (:subject = '' or lower(subject) = :subject)
                  and (:exam = '' or lower(exam_name) = lower(:exam))
                  and (:group = '' or exam_name = :group or exam_name like :groupPrefix)
                  and (:topic = '' or exists (select 1 from unnest(topics) t where lower(t) = lower(:topic)))
                  and (:term = '' or %s @@ websearch_to_tsquery('simple', :term)
                       or title %% :term or title ilike :prefix escape '!')
                """.formatted(searchVector(scope)) + suffix)
                .param("exam", query.exam().strip()).param("topic", query.topic().strip())
                .param("group", query.examGroup()).param("groupPrefix", query.examGroup() + " %")
                .param("scope", scope.name()).param("institution", institution)
                .param("kind", query.materialType() == null ? null : query.materialType().name())
                .param("branch", query.branch().strip()).param("semester", query.semester())
                .param("subject", subject).param("term", term)
                .param("prefix", term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
    }

    private JdbcClient.StatementSpec marketplaceQuery(String select, String suffix, UUID institution, ListingSearch query) {
        var filters = query.marketplace();
        return db.sql(select + " " + """
                from listings.listing
                left join listings.marketplace_item on code = marketplace_item_code
                where scope = 'CAMPUS_MARKETPLACE' and institution_id = :institution and status = 'APPROVED'
                  and (cast(:category as text) is null or category = :category)
                  and (cast(:subcategory as text) is null or subcategory = :subcategory)
                  and (cast(:item as text) is null or marketplace_item_code = :item)
                  and (cast(:condition as text) is null or item_condition = :condition)
                  and (cast(:saleType as text) is null or
                       coalesce(sale_type, case when price_minor = 0 then 'GIVEAWAY' else 'FIXED_PRICE' end) = :saleType)
                  and (cast(:minPrice as integer) is null or price_minor >= :minPrice)
                  and (cast(:maxPrice as integer) is null or price_minor <= :maxPrice)
                  and (:term = ''
                       or strpos(lower(concat_ws(' ', title, category, subcategory, item, brand_model)), lower(:term)) > 0
                       or (length(:term) >= 4 and word_similarity(lower(:term),
                           lower(concat_ws(' ', title, category, subcategory, item, brand_model))) >= 0.5)
                       or to_tsvector('simple', concat_ws(' ', title, category, subcategory, item, brand_model))
                          @@ plainto_tsquery('simple', :term))
                """ + suffix)
                .param("institution", institution).param("term", query.q().strip())
                .param("category", filters.category()).param("subcategory", filters.subcategory()).param("item", filters.item())
                .param("condition", filters.condition() == null ? null : filters.condition().name())
                .param("saleType", filters.saleType() == null ? null : filters.saleType().name())
                .param("minPrice", filters.minPrice()).param("maxPrice", filters.maxPrice());
    }

    public List<MarketplaceItem> marketplaceCatalog() {
        return db.sql("select code, category, subcategory, item from listings.marketplace_item order by category, subcategory, item")
                .query(MarketplaceItem.class).list();
    }

    public boolean marketplaceItemExists(String code) {
        return db.sql("select exists (select 1 from listings.marketplace_item where code = :code)")
                .param("code", code).query(Boolean.class).single();
    }

    public Map<UUID, Metrics> metrics(List<UUID> ids, UUID viewer) {
        if (ids.isEmpty()) return Map.of();
        return db.sql("""
                select l.id, likes.total, likes.liked, coalesce(a.downloads, 0) as downloads,
                       reviews.rating, reviews.votes, d.page_count
                from listings.listing l
                left join listings.note_activity a on a.listing = l.id
                left join assets.document d on d.id = l.asset_id
                cross join lateral (
                    select count(*) as total, count(*) filter (where member = :viewer) > 0 as liked
                    from listings.note_like where listing = l.id
                ) likes
                cross join lateral (
                    select round(avg(stars), 1)::double precision as rating, count(*) as votes
                    from listings.review where listing = l.id
                ) reviews
                where l.id in (:ids)
                """).param("ids", ids).param("viewer", viewer)
                .query((rs, n) -> Map.entry(rs.getObject("id", UUID.class),
                        new Metrics(rs.getLong("total"), rs.getBoolean("liked"), rs.getLong("downloads"),
                                rs.getObject("rating", Double.class), rs.getLong("votes"), rs.getObject("page_count", Integer.class))))
                .list().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public List<College> materialColleges() {
        return db.sql("""
                select c.campus_id as id, c.name,
                       (select string_agg(a.alias, ', ' order by a.alias)
                        from institutions.catalog_alias a where a.code = c.code) as aliases
                from institutions.catalog_college c
                join (select institution_id, count(*) as uploads, max(published_at) as latest
                      from listings.listing where scope = 'CAMPUS_MATERIALS' and status = 'APPROVED'
                      group by institution_id) notes on notes.institution_id = c.campus_id
                order by notes.uploads desc, notes.latest desc, c.name, c.code
                """).query(College.class).list();
    }

    public MaterialFilters materialFilters(UUID institution, List<College> colleges) {
        var source = """
                 from listings.listing where scope = 'CAMPUS_MATERIALS' and status = 'APPROVED'
                   and (cast(:institution as uuid) is null or institution_id = :institution)
                """;
        var branches = db.sql("select min(branch)" + source + " and branch is not null group by lower(branch) order by lower(branch)")
                .param("institution", institution).query(String.class).list();
        var semesters = db.sql("select distinct semester" + source + " and semester is not null order by semester")
                .param("institution", institution).query(Integer.class).list();
        return new MaterialFilters(branches, semesters, colleges, institution);
    }

    public Optional<Listing> find(UUID id, boolean lock) {
        return db.sql("select " + COLUMNS + " from listings.listing where id = :id" + (lock ? " for update" : ""))
                .param("id", id).query(LISTING).optional();
    }

    public Optional<Listing> withAttachment(UUID asset) {
        return db.sql("select " + COLUMNS + " from listings.listing where asset_id = :asset and status <> 'ARCHIVED'")
                .param("asset", asset).query(LISTING).optional();
    }

    public LibraryCounts counts(UUID owner) {
        return db.sql("""
                select count(*) filter (where status = 'APPROVED') as published,
                       count(*) filter (where status in ('DRAFT','REJECTED','ARCHIVED')) as drafts,
                       count(*) filter (where status = 'PENDING') as pending,
                       (select count(*)
                """ + NoteCommunityRepository.VISIBLE_BOOKMARKS + """
                       ) as saved,
                       coalesce(sum(a.views),0) as views,
                       (select count(*) from listings.follow where author=:member) as followers,
                       (select count(*) from listings.follow where follower=:member) as following
                from listings.listing l left join listings.note_activity a on a.listing=l.id
                where l.owner_id = :member
                """).param("member", owner).query(LibraryCounts.class).single();
    }

    public List<ListingResponse> minePage(UUID owner, boolean drafts, int page, String title, Scope scope) {
        String statuses = drafts ? "('DRAFT','REJECTED','ARCHIVED')" : "('APPROVED','PENDING')";
        String activity = drafts ? "created_at" : "coalesce(published_at, created_at)";
        return db.sql("select " + COLUMNS + """
                        , exists(select 1 from listings.content_moderation m
                            where m.listing_id=l.id and m.revision=l.revision and l.status='PENDING'
                            and m.moderated_at is null and m.flag_reasons='[]'::jsonb) as scan_in_progress
                        from listings.listing l where owner_id = :owner and status in
                        """ + statuses
                        + " and (cast(:scope as varchar) is null or scope = :scope) and strpos(lower(title), lower(:title)) > 0"
                        + " order by " + activity + " desc, id limit 21 offset :offset")
                .param("scope", scope == null ? null : scope.name()).param("title", title.strip())
                .param("owner", owner).param("offset", page * 20).query(RESPONSE).list();
    }

    public List<Listing> mine(UUID owner) {
        return db.sql("select " + COLUMNS + " from listings.listing where owner_id = :owner order by created_at desc limit 100")
                .param("owner", owner).query(LISTING).list();
    }

    public List<Listing> queue() {
        return db.sql("select " + COLUMNS + " from listings.listing where status = 'PENDING' order by created_at limit 100")
                .query(LISTING).list();
    }

    public void insert(Listing listing) {
        values(db.sql("""
                insert into listings.listing(id, owner_id, scope, institution_id, title, description, subject, price_minor, asset_id, pickup_location, pickup_place_id, extra_photo_count, material_type, semester, item_condition, branch, custom_material_type, marketplace_item_code, brand_model, sale_type, exam_name, topics)
                values (:id, :owner, :scope, :college, :title, :description, :subject, :price, :asset, :location, :place, :count, :kind, :semester, :condition, :branch, :customMaterialType, :marketplaceItemCode, :brandModel, :saleType, :examName, :topics)
                """), listing).update();
    }

    public void replace(Listing listing) {
        values(db.sql("""
                update listings.listing set scope = :scope, institution_id = :college, title = :title,
                    description = :description, subject = :subject, price_minor = :price, asset_id = :asset,
                    pickup_location = :location, pickup_place_id = :place, extra_photo_count = :count, material_type = :kind, semester = :semester, item_condition = :condition, branch = :branch, custom_material_type = :customMaterialType,
                    marketplace_item_code = :marketplaceItemCode, brand_model = :brandModel, sale_type = :saleType,
                    exam_name = :examName, topics = :topics,
                    status = case when status = 'APPROVED' then status else 'DRAFT' end, revision = revision + 1
                where id = :id and owner_id = :owner
                """), listing).update();
    }

    public void delete(UUID id, UUID owner) {
        db.sql("delete from listings.listing where id = :id and owner_id = :owner")
                .param("id", id).param("owner", owner).update();
    }

    public List<UUID> photos(UUID id) {
        return db.sql("select asset_id from listings.listing_photo where listing_id = :id order by position")
                .param("id", id).query(UUID.class).list();
    }

    public void replacePhotos(UUID id, List<UUID> photos) {
        db.sql("delete from listings.listing_photo where listing_id = :id").param("id", id).update();
        for (int index = 0; index < photos.size(); index++) {
            db.sql("insert into listings.listing_photo(listing_id, position, asset_id) values (:id, :position, :asset)")
                    .param("id", id).param("position", index + 1).param("asset", photos.get(index)).update();
        }
    }

    public Listing transition(UUID id, Status status) {
        return db.sql("""
                update listings.listing set status = :status,
                    published_at = case when :status = 'APPROVED' then now() else published_at end
                where id = :id returning
                """ + COLUMNS).param("id", id).param("status", status.name()).query(LISTING).single();
    }

    private JdbcClient.StatementSpec values(JdbcClient.StatementSpec statement, Listing listing) {
        return statement.param("id", listing.id()).param("owner", listing.ownerId()).param("scope", listing.scope().name())
                .param("college", listing.institutionId()).param("title", listing.title()).param("description", listing.description())
                .param("examName", listing.examName()).param("topics", listing.topics(), java.sql.Types.ARRAY)
                .param("subject", listing.subject()).param("price", listing.priceMinor()).param("asset", listing.assetId())
                .param("semester", listing.semester()).param("condition", listing.itemCondition() == null ? null : listing.itemCondition().name())
                .param("branch", listing.branch()).param("customMaterialType", listing.customMaterialType())
                .param("marketplaceItemCode", listing.marketplaceItemCode()).param("brandModel", listing.brandModel())
                .param("saleType", listing.saleType() == null ? null : listing.saleType().name())
                .param("kind", listing.materialType() == null ? null : listing.materialType().name())
                .param("location", listing.pickupLocation()).param("place", listing.pickupPlaceId()).param("count", listing.extraPhotoCount());
    }
}
