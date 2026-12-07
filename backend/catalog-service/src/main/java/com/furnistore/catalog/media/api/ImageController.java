package com.furnistore.catalog.media.api;

import com.furnistore.catalog.media.application.ImageService;
import com.furnistore.commons.core.error.CommonErrorCode;
import com.furnistore.commons.core.error.DomainException;
import com.furnistore.commons.web.openapi.ApiAudience;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** Product images. Stored privately; read through short-lived signed URLs. */
@RestController
@Validated
@RequestMapping("/api/v1/products/{productId}/images")
@Tag(name = "Product images", description = "Photos of products and variants (JPEG, PNG, WebP; up to 5 MB, 10 per product)")
@ApiAudience(ApiAudience.Audience.ADMIN)
class ImageController {

    private final ImageService images;
    private final MediaApiMapper mapper;

    ImageController(ImageService images, MediaApiMapper mapper) {
        this.images = images;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize("@authz.can('product:read')")
    @Operation(summary = "List a product's images", description = "By sort order. URLs expire after a few minutes; "
            + "list again for fresh ones.")
    @ApiResponse(responseCode = "200", description = "Images")
    List<MediaDtos.ImageResponse> list(@PathVariable UUID productId) {
        return mapper.toResponses(images.list(productId));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Upload an image", description = """
            The type is taken from the file's content (JPEG, PNG or WebP), never from its name or the declared \
            type. At most 5 MB and 10 images per product; the first becomes the main image.""")
    @ApiResponse(responseCode = "201", description = "Image stored")
    @ApiResponse(responseCode = "409", description = "10 images already (IMAGE_LIMIT_REACHED)")
    @ApiResponse(responseCode = "413", description = "Larger than 5 MB (PAYLOAD_TOO_LARGE)")
    @ApiResponse(responseCode = "415", description = "Not a JPEG, PNG or WebP image (UNSUPPORTED_MEDIA_TYPE)")
    MediaDtos.ImageResponse upload(
            @PathVariable UUID productId,
            @RequestPart("file") MultipartFile file,
            @Parameter(description = "The variant shown") @RequestParam(required = false) @Nullable UUID variantId,
            @Parameter(example = "Oslo sofa in grey velvet, front view") @RequestParam(required = false)
            @Nullable @Size(max = 200) String altEn,
            @RequestParam(required = false) @Nullable @Size(max = 200) String altAr) {
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            throw new DomainException(CommonErrorCode.MALFORMED_REQUEST, "The upload could not be read");
        }
        return mapper.toResponse(images.upload(productId, new ImageService.ImageUpload(content, variantId, altEn, altAr)));
    }

    @PatchMapping("/{imageId}")
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Change an image", description = "Order, alt texts, the variant shown, or make it the main image.")
    @ApiResponse(responseCode = "200", description = "Image updated")
    @ApiResponse(responseCode = "409", description = "Changed by someone else (CONCURRENT_MODIFICATION)")
    MediaDtos.ImageResponse update(@PathVariable UUID productId, @PathVariable UUID imageId,
                                   @Valid @RequestBody MediaDtos.ImageUpdateRequest request) {
        return mapper.toResponse(images.update(productId, imageId, request.toUpdate()));
    }

    @DeleteMapping("/{imageId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("@authz.can('product:write')")
    @Operation(summary = "Delete an image", description = "The stored file is removed too.")
    @ApiResponse(responseCode = "204", description = "Image deleted")
    @ApiResponse(responseCode = "404", description = "No such image on this product")
    void delete(@PathVariable UUID productId, @PathVariable UUID imageId) {
        images.delete(productId, imageId);
    }
}
