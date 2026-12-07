package com.furnistore.catalog;

import com.furnistore.catalog.support.AbstractCatalogServiceIT;
import com.furnistore.commons.test.FurniStoreMinio;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import javax.imageio.ImageIO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Product images in MinIO: content checks, presigned URLs, limits, deletion and tenant isolation. */
class ImageIT extends AbstractCatalogServiceIT {

    private static byte[] png() throws Exception {
        BufferedImage image = new BufferedImage(4, 3, BufferedImage.TYPE_INT_RGB);
        image.setRGB(1, 1, 0x808080);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static String key(JsonNode image) {
        return key(image.path("url").asString());
    }

    private static String key(String url) {
        String path = URI.create(url).getPath();
        return path.substring(path.indexOf(BUCKET) + BUCKET.length() + 1);
    }

    @Test
    void shouldStoreServeAndDeleteImages() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        String path = "/api/v1/products/" + sofa.productId() + "/images";
        byte[] png = png();

        // The declared name and type do not matter: the content does.
        JsonNode image = json(upload(path, tenant.managerToken(), "sofa.jpg", "image/jpeg", png), 201);
        assertThat(image.path("contentType").asString()).isEqualTo("image/png");
        assertThat(image.path("primary").asBoolean()).isTrue();
        assertThat(image.path("sizeBytes").asLong()).isEqualTo(png.length);
        String key = key(image);
        assertThat(key).isEqualTo("tenants/" + tenant.id() + "/products/" + sofa.productId() + "/images/"
                + key.substring(key.lastIndexOf('/') + 1)).endsWith(".png");

        var served = fetch(image.path("url").asString());
        assertThat(served.statusCode()).isEqualTo(200);
        assertThat(served.body()).isEqualTo(png);
        assertThat(fetch(image.path("url").asString().split("\\?")[0]).statusCode())
                .as("the bucket is private").isEqualTo(403);

        JsonNode second = json(upload(path, tenant.managerToken(), "side.png", "image/png", png), 201);
        assertThat(second.path("primary").asBoolean()).isFalse();
        JsonNode updated = json(send("PATCH", path + "/" + id(second), tenant.managerToken(), Map.of(
                "sortOrder", 0, "primary", true, "altEn", "Oslo sofa, side view", "variantId", sofa.variantId().toString())), 200);
        assertThat(updated.path("primary").asBoolean()).isTrue();
        JsonNode list = json(send("GET", path, tenant.clerkToken(), null), 200);
        assertThat(list).filteredOn(node -> node.path("primary").asBoolean()).singleElement()
                .satisfies(node -> assertThat(id(node)).isEqualTo(id(second)));

        assertThat(send("DELETE", path + "/" + id(image), tenant.managerToken(), null).statusCode()).isEqualTo(204);
        await().atMost(Duration.ofSeconds(10)).until(() -> FurniStoreMinio.object(BUCKET, key).isEmpty());
        assertThat(json(send("GET", path, tenant.clerkToken(), null), 200)).hasSize(1);

        JsonNode detail = json(send("GET", "/api/v1/products/" + sofa.productId(), tenant.clerkToken(), null), 200);
        assertThat(detail.path("images")).hasSize(1);
        JsonNode till = json(send("GET", "/api/v1/variants?q=OSLO-01", tenant.clerkToken(), null), 200);
        assertThat(key(till.get(0).path("imageUrl").asString()))
                .as("the till shows the new primary image").isEqualTo(key(second));
    }

    @Test
    void shouldRejectFilesThatAreNotImagesOrTooLarge() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        String path = "/api/v1/products/" + sofa.productId() + "/images";

        byte[] exe = new byte[256];
        exe[0] = 'M';
        exe[1] = 'Z';
        assertProblem(upload(path, tenant.managerToken(), "photo.png", "image/png", exe), 415, "UNSUPPORTED_MEDIA_TYPE");
        assertProblem(upload(path, tenant.managerToken(), "photo.png", "image/png", "<svg onload=alert(1)>".getBytes()),
                415, "UNSUPPORTED_MEDIA_TYPE");
        byte[] large = Arrays.copyOf(png(), 5 * 1024 * 1024 + 1);
        assertProblem(upload(path, tenant.managerToken(), "big.png", "image/png", large), 413, "PAYLOAD_TOO_LARGE");
        assertProblem(upload(path, tenant.clerkToken(), "photo.png", "image/png", png()), 403, "ACCESS_DENIED");
        assertThat(json(send("GET", path, tenant.clerkToken(), null), 200)).isEmpty();
    }

    @Test
    void shouldLimitImagesPerProduct() throws Exception {
        TestTenant tenant = tenant();
        Sellable sofa = sellable(tenant, "OSLO");
        String path = "/api/v1/products/" + sofa.productId() + "/images";
        byte[] png = png();
        for (int i = 0; i < 10; i++) {
            json(upload(path, tenant.managerToken(), "p" + i + ".png", "image/png", png), 201);
        }
        assertProblem(upload(path, tenant.managerToken(), "p10.png", "image/png", png), 409, "IMAGE_LIMIT_REACHED");
    }

    @Test
    void shouldIsolateTenants() throws Exception {
        TestTenant a = tenant();
        TestTenant b = tenant();
        Sellable sofaA = sellable(a, "OSLO");
        String pathA = "/api/v1/products/" + sofaA.productId() + "/images";
        JsonNode image = json(upload(pathA, a.managerToken(), "sofa.png", "image/png", png()), 201);

        assertProblem(send("GET", pathA, b.clerkToken(), null), 404, "RESOURCE_NOT_FOUND");
        assertProblem(upload(pathA, b.managerToken(), "x.png", "image/png", png()), 404, "RESOURCE_NOT_FOUND");
        assertProblem(send("PATCH", pathA + "/" + id(image), b.managerToken(), Map.of("sortOrder", 0, "primary", true)),
                404, "RESOURCE_NOT_FOUND");
        assertProblem(send("DELETE", pathA + "/" + id(image), b.managerToken(), null), 404, "RESOURCE_NOT_FOUND");
        Sellable sofaB = sellable(b, "OSLO");
        assertProblem(send("DELETE", "/api/v1/products/" + sofaB.productId() + "/images/" + id(image), b.managerToken(), null),
                404, "RESOURCE_NOT_FOUND");
        assertThat(FurniStoreMinio.object(BUCKET, key(image))).isPresent();
    }
}
