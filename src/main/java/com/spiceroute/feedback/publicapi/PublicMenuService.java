package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.MenuCategory;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.dining.DiningOrderItemRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.menu.BranchMenuItemOverrideRepository;
import com.spiceroute.feedback.menu.MenuCategoryRepository;
import com.spiceroute.feedback.menu.MenuItemRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PublicMenuService {
    private static final int SALES_LOOKBACK_DAYS = 90;
    private static final long MIN_BRANCH_POPULAR_QUANTITY = 3;
    private static final long MIN_RESTAURANT_POPULAR_QUANTITY = 5;
    private static final int POPULAR_ITEMS_LIMIT = 3;

    private final DiningTableRepository tables;
    private final BranchRepository branches;
    private final RestaurantRepository restaurants;
    private final MenuCategoryRepository categories;
    private final MenuItemRepository items;
    private final BranchMenuItemOverrideRepository overrides;
    private final DiningOrderItemRepository orderItems;

    public PublicMenuService(DiningTableRepository tables, BranchRepository branches,
                             RestaurantRepository restaurants, MenuCategoryRepository categories,
                             MenuItemRepository items, BranchMenuItemOverrideRepository overrides,
                             DiningOrderItemRepository orderItems) {
        this.tables = tables;
        this.branches = branches;
        this.restaurants = restaurants;
        this.categories = categories;
        this.items = items;
        this.overrides = overrides;
        this.orderItems = orderItems;
    }

    /** Returns only sellable menu entries for the restaurant and branch owning this active table QR. */
    @Transactional(readOnly = true)
    public PublicMenuResponse getMenu(String qrToken) {
        DiningTable table = tables.findByQrToken(qrToken).filter(DiningTable::isActive)
                .orElseThrow(PublicMenuService::notFound);
        Branch branch = branches.findById(table.getBranchId()).filter(Branch::isActive)
                .filter(value -> value.getRestaurantId().equals(table.getRestaurantId()))
                .orElseThrow(PublicMenuService::notFound);
        Restaurant restaurant = restaurants.findById(table.getRestaurantId())
                .filter(value -> value.getStatus() == RestaurantStatus.ACTIVE)
                .orElseThrow(PublicMenuService::notFound);

        List<MenuCategory> menuCategories = categories
                .findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurant.getId());
        Map<UUID, List<MenuItem>> itemsByCategory = menuCategories.stream()
                .collect(Collectors.toMap(
                        MenuCategory::getId,
                        category -> items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                                restaurant.getId(), category.getId())
                ));
        List<MenuItem> catalogItems = itemsByCategory.values().stream()
                .flatMap(List::stream)
                .toList();

        Map<UUID, String> categoryNames = menuCategories.stream()
                .collect(Collectors.toMap(MenuCategory::getId, MenuCategory::getName));
        Map<UUID, BranchMenuItemOverride> branchOverrides = catalogItems.isEmpty()
                ? Map.of()
                : overrides.findByBranchIdAndMenuItemIdIn(
                        branch.getId(), catalogItems.stream().map(MenuItem::getId).toList())
                .stream()
                .collect(Collectors.toMap(
                        BranchMenuItemOverride::getMenuItemId, Function.identity()));

        List<MenuItem> sellableItems = catalogItems.stream()
                .filter(item -> isAvailable(item, branchOverrides.get(item.getId())))
                .toList();

        Instant since = Instant.now().minus(SALES_LOOKBACK_DAYS, ChronoUnit.DAYS);
        Map<UUID, Long> branchSales = toSalesMap(
                orderItems.findBranchItemSales(restaurant.getId(), branch.getId(), since));
        Map<UUID, Long> restaurantSales = toSalesMap(
                orderItems.findRestaurantItemSales(restaurant.getId(), since));

        Set<UUID> branchPopular = topItems(branchSales, MIN_BRANCH_POPULAR_QUANTITY);
        Set<UUID> restaurantPopular = topItems(restaurantSales, MIN_RESTAURANT_POPULAR_QUANTITY);

        List<PublicMenuCategory> result = menuCategories.stream()
                .map(category -> {
                    List<PublicMenuItem> sellableCategoryItems = itemsByCategory
                            .getOrDefault(category.getId(), List.of())
                            .stream()
                            .filter(item -> isAvailable(item, branchOverrides.get(item.getId())))
                            .map(item -> PublicMenuItem.from(item, branchOverrides.get(item.getId()))
                                    .withRecommendations(
                                            popularityLabel(item.getId(), branchPopular, restaurantPopular),
                                            relatedItems(item, categoryNames.get(category.getId()),
                                                    sellableItems, categoryNames, branchSales, restaurantSales)
                                    ))
                            .toList();
                    return PublicMenuCategory.from(category, sellableCategoryItems);
                })
                .toList();

        return new PublicMenuResponse(restaurant.getName(), branch.getName(), table.getLabel(),
                restaurant.getLogoUrl(), restaurant.getPrimaryColor(), restaurant.getSlug(), result);
    }

    private static boolean isAvailable(MenuItem item, BranchMenuItemOverride override) {
        return override == null || override.getAvailable() == null
                ? item.isAvailable() : override.getAvailable();
    }

    private static Map<UUID, Long> toSalesMap(List<Object[]> rows) {
        return rows.stream().collect(Collectors.toMap(
                row -> row[0] instanceof UUID id ? id : UUID.fromString(row[0].toString()),
                row -> row[1] instanceof BigDecimal value ? value.longValue()
                        : ((Number) row[1]).longValue()
        ));
    }

    private static Set<UUID> topItems(Map<UUID, Long> sales, long minimumQuantity) {
        return sales.entrySet().stream()
                .filter(entry -> entry.getValue() >= minimumQuantity)
                .sorted(Map.Entry.<UUID, Long>comparingByValue().reversed())
                .limit(POPULAR_ITEMS_LIMIT)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    private static String popularityLabel(
            UUID itemId, Set<UUID> branchPopular, Set<UUID> restaurantPopular) {
        if (branchPopular.contains(itemId)) return "Popular here";
        if (restaurantPopular.contains(itemId)) return "Popular across our branches";
        return null;
    }

    private static List<PublicMenuRecommendation> relatedItems(
            MenuItem current,
            String currentCategory,
            List<MenuItem> availableItems,
            Map<UUID, String> categoryNames,
            Map<UUID, Long> branchSales,
            Map<UUID, Long> restaurantSales) {
        FoodGroup currentGroup = foodGroup(current, currentCategory);
        Set<FoodGroup> targets = switch (currentGroup) {
            case MAIN -> Set.of(FoodGroup.DRINK, FoodGroup.SIDE);
            case SIDE -> Set.of(FoodGroup.MAIN, FoodGroup.DRINK);
            case DESSERT -> Set.of(FoodGroup.DRINK);
            case DRINK -> Set.of(FoodGroup.SIDE);
            case UNKNOWN -> Set.of();
        };

        return availableItems.stream()
                .filter(candidate -> !candidate.getId().equals(current.getId()))
                .filter(candidate -> targets.contains(
                        foodGroup(candidate, categoryNames.get(candidate.getCategoryId()))))
                .sorted(Comparator
                        .comparingLong((MenuItem candidate) ->
                                branchSales.getOrDefault(candidate.getId(), 0L)).reversed()
                        .thenComparing(Comparator.comparingLong((MenuItem candidate) ->
                                restaurantSales.getOrDefault(candidate.getId(), 0L)).reversed())
                        .thenComparing(MenuItem::getName, String.CASE_INSENSITIVE_ORDER))
                .limit(2)
                .map(candidate -> new PublicMenuRecommendation(
                        candidate.getId(),
                        candidate.getName(),
                        "Pairs well with this",
                        pairingReason(currentGroup,
                                foodGroup(candidate, categoryNames.get(candidate.getCategoryId())))
                ))
                .toList();
    }

    private static FoodGroup foodGroup(MenuItem item, String categoryName) {
        String text = (item.getName() + " " + (item.getDescription() == null ? "" : item.getDescription())
                + " " + (categoryName == null ? "" : categoryName)).toLowerCase();

        if (containsAny(text, "drink", "beverage", "juice", "soda", "soft drink", "water",
                "coffee", "tea", "borhani", "lassi", "mojito", "shake", "lemonade")) {
            return FoodGroup.DRINK;
        }
        if (containsAny(text, "dessert", "cake", "ice cream", "brownie", "pudding",
                "sweet", "custard", "pastry")) {
            return FoodGroup.DESSERT;
        }
        if (containsAny(text, "side", "fries", "french fry", "salad", "soup", "naan",
                "bread", "raita", "wedges", "chips", "mashed potato", "appetizer",
                "starter", "snack", "side")) {
            return FoodGroup.SIDE;
        }
        if (containsAny(text, "main", "heavy", "meal", "entree", "biryani", "biriyani", "kacchi", "tehari",
                "polao", "pulao", "rice", "khichuri", "curry", "bhuna",
                "pizza", "burger", "pasta", "steak", "kebab", "platter", "fried chicken",
                "sandwich", "noodles", "roast", "grill", "tandoori")) {
            return FoodGroup.MAIN;
        }
        return FoodGroup.UNKNOWN;
    }

    private static boolean containsAny(String text, String... terms) {
        for (String term : terms) {
            if (text.contains(term)) return true;
        }
        return false;
    }

    private static String pairingReason(FoodGroup source, FoodGroup target) {
        if (source == FoodGroup.MAIN && target == FoodGroup.DRINK) {
            return "A refreshing drink alongside a hearty meal";
        }
        if (source == FoodGroup.MAIN && target == FoodGroup.SIDE) {
            return "A complementary side for your meal";
        }
        if (source == FoodGroup.DESSERT && target == FoodGroup.DRINK) {
            return "A drink to finish your meal";
        }
        if (source == FoodGroup.SIDE && target == FoodGroup.MAIN) {
            return "A main dish to complete your meal";
        }
        if (source == FoodGroup.SIDE && target == FoodGroup.DRINK) {
            return "A refreshing drink with this side";
        }
        return "A tasty addition to your order";
    }

    private enum FoodGroup { MAIN, DRINK, SIDE, DESSERT, UNKNOWN }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "QR code not found or inactive");
    }
}
