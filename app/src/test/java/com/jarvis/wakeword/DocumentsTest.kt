package com.jarvis.wakeword

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentsTest {
    @Test fun formats() {
        assertEquals(DocumentText.Format.PDF, DocumentText.wanted("make a pdf about solar power"))
        assertEquals(DocumentText.Format.PDF, DocumentText.wanted("save this as pdf"))
        assertEquals(DocumentText.Format.WORD, DocumentText.wanted("convert this to word"))
        assertEquals(DocumentText.Format.CSV, DocumentText.wanted("turn it into a csv"))
        assertNull(DocumentText.wanted("make a summary of this pdf"))
        assertNull(DocumentText.wanted("what is a pdf"))
    }

    @Test fun topicsChoicesAndLinks() {
        assertEquals("solar power", DocumentText.topic("make a pdf about solar power"))
        assertNull(DocumentText.topic("make a pdf of this"))
        assertEquals(DocumentText.Choice.SHARE, DocumentText.choice("share it"))
        assertNull(DocumentText.choice("open youtube"))
        assertEquals("https://a.com/x", DocumentText.link("check https://a.com/x."))
    }

    @Test fun tables() {
        assertEquals("a,b\n1,'=2", DocumentText.csv("| a | b |\n|---|---|\n| 1 | =2 |"))
        assertTrue(DocumentText.docx("a < b").size > 200)
    }
}
