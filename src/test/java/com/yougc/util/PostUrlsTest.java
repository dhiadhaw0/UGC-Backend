package com.yougc.util;

import com.yougc.enums.SocialPlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class PostUrlsTest {

    @ParameterizedTest
    @CsvSource({
            "https://www.tiktok.com/@nom/video/7301234567890123456, TIKTOK",
            "https://vm.tiktok.com/ZMabc/, TIKTOK",
            "https://www.instagram.com/p/AbCdEf/, INSTAGRAM",
            "https://instagr.am/reel/XyZ/, INSTAGRAM",
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ, YOUTUBE",
            "https://youtu.be/dQw4w9WgXcQ, YOUTUBE",
            "https://m.youtube.com/shorts/dQw4w9WgXcQ, YOUTUBE"})
    void theNetworkIsRecognisedFromTheHost(String url, SocialPlatform expected) {
        assertThat(PostUrls.platformOf(url)).contains(expected);
    }

    @ParameterizedTest
    @CsvSource({"https://example.com/video/1", "https://nottiktok.com/video/1", "https://tiktok.com.evil.example/video/1", "not a url", "''"})
    void anyOtherHostIsNotASupportedNetwork(String url) {
        assertThat(PostUrls.platformOf(url)).isEmpty();
    }

    @Test
    void theTiktokVideoIdIsTheNumberAfterVideo() {
        assertThat(PostUrls.tiktokVideoId("https://www.tiktok.com/@nom/video/7301234567890123456?is_from_webapp=1")).contains("7301234567890123456");
        assertThat(PostUrls.tiktokVideoId("https://www.tiktok.com/@nom")).isEmpty();
    }

    @Test
    void theYoutubeVideoIdIsFoundInEveryUrlShape() {
        assertThat(PostUrls.youtubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10")).contains("dQw4w9WgXcQ");
        assertThat(PostUrls.youtubeVideoId("https://www.youtube.com/watch?list=PL1&v=dQw4w9WgXcQ")).contains("dQw4w9WgXcQ");
        assertThat(PostUrls.youtubeVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc")).contains("dQw4w9WgXcQ");
        assertThat(PostUrls.youtubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ")).contains("dQw4w9WgXcQ");
        assertThat(PostUrls.youtubeVideoId("https://www.youtube.com/channel/UC123")).isEmpty();
    }

    @Test
    void canonicalAddressesIgnoreQueryFragmentSlashAndWww() {
        assertThat(PostUrls.canonical("https://www.instagram.com/p/AbCdEf/?utm_source=ig")).isEqualTo("instagram.com/p/AbCdEf");
        assertThat(PostUrls.canonical("https://INSTAGRAM.com/p/AbCdEf#x")).isEqualTo(PostUrls.canonical("https://www.instagram.com/p/AbCdEf/"));
    }
}
