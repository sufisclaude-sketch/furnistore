package com.furnistore.catalog.category.application;

import java.util.List;

/** A category with its subcategories, for the tree view. */
public record CategoryNode(CategoryView category, List<CategoryNode> children) {
}
