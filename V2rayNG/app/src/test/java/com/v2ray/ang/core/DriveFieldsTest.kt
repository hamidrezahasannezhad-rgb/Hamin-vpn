package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DriveFieldsTest {
    @Test fun readsLegacyProfile() {
        assertEquals(listOf("id", "secret", "token"), DriveFields.read("id,secret,token"))
    }

    @Test fun keepsPositionsWhenEditedOutOfOrder() {
        val last = DriveFields.replace("", 2, "token")
        assertEquals(",,token", last)
        assertEquals("id,secret,token", DriveFields.replace(DriveFields.replace(last, 0, "id"), 1, "secret"))
        assertEquals("", DriveFields.replace(last, 2, ""))
    }

    @Test fun rejectsPastedCsvInOneField() {
        assertEquals("a,b,c", DriveFields.replace("a,b,c", 1, "other,value"))
        assertEquals("a,b,c", DriveFields.replace("a,b,c", 1, "other،value"))
    }

    @Test fun checksCredentials() {
        assertTrue(DriveFields.valid(listOf(" id ", "secret", "token")))
        assertFalse(DriveFields.valid(listOf("id", null, "token")))
        assertFalse(DriveFields.valid(listOf("id", " ", "token")))
        assertFalse(DriveFields.valid(listOf("id", "secret", "token", "extra")))
        assertFalse(DriveFields.valid(listOf("id", "secret", "two words")))
    }

    @Test fun expectsIdInsteadOfFolderLink() {
        assertTrue(DriveFields.validFolder(" abc_123-Z "))
        assertFalse(DriveFields.validFolder("https://drive.google.com/drive/folders/123"))
        assertFalse(DriveFields.validFolder(" "))
    }

    @Test fun blocksNestedDriveExport() {
        assertFalse(DriveFields.canCopy("""{"outbounds":[{},{"streamSettings":{"xdriveSettings":{"secrets":[]}}}]}"""))
        assertFalse(DriveFields.canCopy("""{"XDriveSettings":{}}"""))
    }

    @Test fun permitsOrdinaryConfigAndFailsClosedOnBrokenInput() {
        assertTrue(DriveFields.canCopy("""{"outbounds":[{"tag":"xdriveSettings"}]}"""))
        assertFalse(DriveFields.canCopy("{"))
    }
}
