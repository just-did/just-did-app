package com.zhouyp.justdid.data.migration

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationImportStatusTaskTest {
    @Test fun originalCompletedReceiptCanBeReusedOnlyWhenItsIdMatches() {
        assertTrue(migrationImportStatusTaskMatches("new", MigrationRole.IMPORT, "old", "COMPLETED", "old"))
        assertFalse(migrationImportStatusTaskMatches("new", MigrationRole.IMPORT, "old", "COMPLETED", "other"))
        assertFalse(migrationImportStatusTaskMatches("new", MigrationRole.IMPORT, "old", "RECEIVING", "old"))
        assertFalse(migrationImportStatusTaskMatches("new", MigrationRole.RECEIPT, "old", "COMPLETED", "old"))
        assertTrue(migrationImportStatusTaskMatches("new", MigrationRole.IMPORT, "new", "RECEIVING", null))
    }
}
