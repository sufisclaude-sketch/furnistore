package com.furnistore.catalog.media.api;

import com.furnistore.catalog.media.application.ImageView;
import com.furnistore.catalog.shared.api.CatalogApiMapperConfig;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(config = CatalogApiMapperConfig.class)
public interface MediaApiMapper {

    MediaDtos.ImageResponse toResponse(ImageView view);

    List<MediaDtos.ImageResponse> toResponses(List<ImageView> views);
}
