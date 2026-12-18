package io.github.nawat_org.ufuq.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for extraction retry heuristics in [MediaInfoRepositoryImpl]. */
class MediaInfoRetryTest {
    @Test
    fun `retries with browser impersonation on 403, Cloudflare or impersonate errors`() {
        assertTrue(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("ERROR: unable to download webpage: HTTP Error 403: Forbidden"))
        assertTrue(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("ERROR: [generic] Cloudflare anti-bot challenge"))
        assertTrue(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("WARNING: The extractor is attempting impersonation"))
        assertTrue(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("ERROR: HTTP Error 403: Blocked"))

        assertFalse(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("ERROR: Video unavailable"))
        assertFalse(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("ERROR: Sign in to confirm your age"))
        assertFalse(MediaInfoRepositoryImpl.shouldRetryWithImpersonation("ERROR: Unsupported URL"))
    }

    @Test
    fun `retries YouTube extraction once when n challenge solving fails`() {
        assertTrue(MediaInfoRepositoryImpl.shouldRetryChallenge("WARNING: [youtube] n challenge solving failed: missing player"))
        assertFalse(MediaInfoRepositoryImpl.shouldRetryChallenge(""))
        assertFalse(MediaInfoRepositoryImpl.shouldRetryChallenge(null))
    }
}
