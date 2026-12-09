package io.github.joaoserrao.minimalbrowser;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Regression tests for the lightweight ad/tracker request filter. */
public class WebViewHolderAdBlockTest {

    @Test
    public void blocksKnownAdvertisingAndTrackingDomains() {
        assertTrue(WebViewHolder.isBlockedHost("doubleclick.net"));
        assertTrue(WebViewHolder.isBlockedHost("stats.google-analytics.com"));
        assertTrue(WebViewHolder.isBlockedHost("pixel.criteo.com"));
    }

    @Test
    public void blocksKnownAdLabelsOnSubdomains() {
        assertTrue(WebViewHolder.isBlockedHost("ads.example.com"));
        assertTrue(WebViewHolder.isBlockedHost("analytics.example.com"));
    }

    @Test
    public void doesNotMatchAdDomainAsAnArbitrarySubstring() {
        assertFalse(WebViewHolder.isBlockedHost("notdoubleclick.net.evil.example"));
        assertFalse(WebViewHolder.isBlockedHost("doubleclick.net.example.org"));
    }

    @Test
    public void doesNotBlockOrdinaryWordsContainingAds() {
        assertFalse(WebViewHolder.isBlockedHost("downloads.example.com"));
        assertFalse(WebViewHolder.isBlockedHost("threads.example.com"));
        assertFalse(WebViewHolder.isBlockedHost("ad.nl"));
    }

    @Test
    public void blocksKnownAdRequestPaths() {
        assertTrue(WebViewHolder.isBlockedUrl("https://example.com/pagead/slot"));
        assertTrue(WebViewHolder.isBlockedUrl("https://example.com/ads/banner.js"));
    }

    @Test
    public void doesNotBlockOrdinaryDownloadPaths() {
        assertFalse(WebViewHolder.isBlockedUrl("https://example.com/downloads/file.zip"));
    }
}
