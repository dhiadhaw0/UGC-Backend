package com.yougc.mapper;

import com.yougc.dto.BriefDtos.BriefView;
import com.yougc.entity.Brief;
import org.mapstruct.Mapper;

@Mapper
public interface BriefMapper {

    BriefView toView(Brief brief);
}
