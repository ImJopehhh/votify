package net.mappleproject.votify.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerServiceTest {

    @Test
    void detectsNewerPatchMinorAndMajorVersions() {
        assertTrue(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.0"));
        assertTrue(UpdateCheckerService.isNewerVersion("v1.3.0", "1.2.1"));
        assertTrue(UpdateCheckerService.isNewerVersion("2.0.0", "1.9.9"));
        assertTrue(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.1-beta"));
    }

    @Test
    void returnsFalseForSameOrOlderVersions() {
        assertFalse(UpdateCheckerService.isNewerVersion("1.2.1", "1.2.1"));
        assertFalse(UpdateCheckerService.isNewerVersion("v1.2.0", "1.2.1"));
        assertFalse(UpdateCheckerService.isNewerVersion("1.2.1-beta", "1.2.1"));
        assertFalse(UpdateCheckerService.isNewerVersion("", "1.2.1"));
    }

    @Test
    void parsesValidGithubReleaseJson() {
        String json = """
                {
                  "tag_name": "v1.2.2",
                  "html_url": "https://github.com/ImJopehhh/votify/releases/tag/v1.2.2"
                }
                """;
        UpdateCheckerService.UpdateCheckResult result = UpdateCheckerService.parseLatestRelease(json, "1.2.1");

        assertNull(result.errorMessage());
        assertTrue(result.hasUpdate());
        assertFalse(result.upToDate());
        assertEquals("1.2.2", result.latestVersion());
        assertEquals("1.2.1", result.currentVersion());
        assertEquals("https://github.com/ImJopehhh/votify/releases/tag/v1.2.2", result.releaseUrl());
    }

    @Test
    void sanitizesNonHttpsReleaseUrlAndHandlesMalformedJson() {
        String unsafeUrlJson = """
                {
                  "tag_name": "v1.2.1",
                  "html_url": "http://insecure.example.com/release"
                }
                """;
        UpdateCheckerService.UpdateCheckResult safeResult = UpdateCheckerService.parseLatestRelease(unsafeUrlJson, "1.2.1");
        assertFalse(safeResult.hasUpdate());
        assertEquals(UpdateCheckerService.DEFAULT_RELEASES_URL, safeResult.releaseUrl());

        UpdateCheckerService.UpdateCheckResult invalidJson = UpdateCheckerService.parseLatestRelease("{bad", "1.2.1");
        assertNotNull(invalidJson.errorMessage());
        assertFalse(invalidJson.hasUpdate());
    }
}
