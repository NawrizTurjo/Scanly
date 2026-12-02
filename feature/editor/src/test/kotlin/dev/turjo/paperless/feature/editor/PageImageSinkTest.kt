package dev.turjo.paperless.feature.editor

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PageImageSinkTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun sharesWithSameNameKeepTheirOwnBytes() {
        val source = temp.newFile("source.jpg")
        source.writeText("first")
        val first = stagePageShare(temp.root, source, "page.jpg")
        source.writeText("second")
        val second = stagePageShare(temp.root, source, "page.jpg")
        assertNotEquals(first, second)
        assertEquals("page.jpg", first.name)
        assertEquals("page.jpg", second.name)
        assertEquals("first", first.readText())
        assertEquals("second", second.readText())
    }
}
