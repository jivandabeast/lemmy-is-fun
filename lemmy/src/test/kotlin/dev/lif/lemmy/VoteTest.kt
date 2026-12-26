package dev.lif.lemmy

import org.junit.Assert.assertEquals
import org.junit.Test

class VoteTest {
    private fun post(vote: Int?, score: Long) =
        PostView(Post(1, "p"), Person(1, "a"), Community(1, "c"), PostAggregates(score), myVote = vote)

    private fun PostView.result() = myVote to counts.score

    @Test fun `voting moves the score by one`() = assertEquals(1 to 11L, post(null, 10).voted(1).result())
    @Test fun `voting the same way again takes it back`() = assertEquals(0 to 10L, post(1, 11).voted(1).result())
    @Test fun `switching moves the score by two`() = assertEquals(-1 to 9L, post(1, 11).voted(-1).result())
}
