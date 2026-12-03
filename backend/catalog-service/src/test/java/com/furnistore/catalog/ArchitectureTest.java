package com.furnistore.catalog;

import com.furnistore.commons.test.FurniStoreArchitectureRules;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** CLAUDE.md coding conventions, enforced (see FurniStoreArchitectureRules). */
@AnalyzeClasses(packages = "com.furnistore.catalog", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule conventions = FurniStoreArchitectureRules.ALL;
}
