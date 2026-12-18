package com.zhouyp.justdid.data.repository

import com.zhouyp.justdid.domain.model.PushResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MigrationPushRejectionTest {
    @Test fun migrationConflictPreservesBatchForRetry() {
        val response = migrationPushRejection(409, """{"code":"MIGRATION_IN_PROGRESS"}""")
        assertEquals(PushResult.Error("电脑正在迁移，同步稍后重试"), response)
    }

    @Test fun desktopNumericCodeAndChineseMessageAreRecognized() {
        val response = migrationPushRejection(409, """{"code":409,"message":"迁移期间禁止写入"}""")
        assertEquals(PushResult.Error("电脑正在迁移，同步稍后重试"), response)
    }

    @Test fun malformedConflictCannotDiscardABatch() {
        assertEquals(PushResult.Error("电脑暂不能接收，同步稍后重试"), migrationPushRejection(409, null))
        assertEquals(PushResult.Error("电脑暂不能接收，同步稍后重试"), migrationPushRejection(409, "not JSON"))
    }

    @Test fun conflictIsNeverSuccessOrDiscardableDespiteBody() {
        for (message in listOf("同步成功", "批数据解析失败")) {
            val response = migrationPushRejection(409, """{"message":"$message"}""")
            assertEquals(PushResult.Error("电脑暂不能接收，同步稍后重试"), response)
        }
    }

    @Test fun otherStatusCodesKeepLegacyClassification() {
        assertNull(migrationPushRejection(200, """{"message":"同步成功"}"""))
        assertNull(migrationPushRejection(400, """{"message":"批数据解析失败"}"""))
    }
}
