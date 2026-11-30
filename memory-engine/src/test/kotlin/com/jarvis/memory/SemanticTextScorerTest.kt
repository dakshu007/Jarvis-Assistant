package com.jarvis.memory

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SemanticTextScorerTest {

    @Test
    fun `semantic scorer ranks matching user preferences highest`() {
        val tamil = SemanticTextScorer.score("what language do I prefer in morning", "Morning language preference Tamil")
        val unrelated = SemanticTextScorer.score("what language do I prefer in morning", "Grocery list apples bananas milk")
        assertThat(tamil).isGreaterThan(unrelated)
        assertThat(tamil).isGreaterThan(0.3)
    }
}
