package com.yougc.mapper;

import com.yougc.dto.FileDtos.FileView;
import com.yougc.entity.StoredFile;
import org.mapstruct.Mapper;

/** Fichiers -> vues d'administration (MapStruct). */
@Mapper
public interface FileMapper {

    FileView toView(StoredFile file);
}
