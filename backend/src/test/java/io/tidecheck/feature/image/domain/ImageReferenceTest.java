package io.tidecheck.feature.image.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ImageReferenceTest {

    @Test
    void normalizesHostAndRepositoryButKeepsTagAndDigestCase() {
        assertEquals("ghcr.io/team/app:V1.0", ImageReference.normalize("GHCR.IO/Team/App:V1.0"));
        assertEquals(
                "registry.example.com/app@sha256:AbC",
                ImageReference.normalize("Registry.Example.com/App@sha256:AbC"));
    }

    @Test
    void keepsPortAsPartOfTheHost() {
        assertEquals("localhost:5000/team/app:1.0", ImageReference.normalize("localhost:5000/team/app:1.0"));
    }

    @Test
    void detectsExplicitRegistryHost() {
        assertEquals("ghcr.io", ImageReference.parse("ghcr.io/org/app:1").host());
        assertEquals("localhost:5000", ImageReference.parse("localhost:5000/app").host());
        assertNull(ImageReference.parse("nginx:latest").host());
        assertNull(ImageReference.parse("team/app").host());
    }

    @Test
    void parsesTagAndDigest() {
        ImageReference reference = ImageReference.parse("ghcr.io/org/app:1.0@sha256:abc");
        assertEquals("ghcr.io", reference.host());
        assertEquals("org/app", reference.repository());
        assertEquals("1.0", reference.tag());
        assertEquals("sha256:abc", reference.digest());
    }

    @Test
    void extractsHostFromRegistryUrl() {
        assertEquals("ghcr.io", ImageReference.hostFromUrl("https://ghcr.io"));
        assertEquals("localhost", ImageReference.hostFromUrl("localhost:5000"));
        assertNull(ImageReference.hostFromUrl("not a url"));
    }

    @Test
    void leavesBlankReferencesUntouched() {
        assertNull(ImageReference.normalize(null));
        assertEquals("   ", ImageReference.normalize("   "));
    }
}
