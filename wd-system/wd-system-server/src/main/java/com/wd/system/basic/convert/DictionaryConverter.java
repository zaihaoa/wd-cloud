package com.wd.system.basic.convert;

import com.wd.system.basic.domain.dto.DictionaryItemExportDTO;
import com.wd.system.basic.domain.dto.DictionaryItemPageDTO;
import com.wd.system.basic.domain.entity.Dictionary;
import com.wd.system.basic.domain.entity.DictionaryItem;
import com.wd.system.basic.domain.vo.DictionaryDetailVO;
import com.wd.system.basic.domain.vo.DictionaryItemDetailVO;
import com.wd.system.basic.domain.vo.DictionaryItemPageVO;
import com.wd.system.basic.domain.vo.DictionaryListVO;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface DictionaryConverter {

    DictionaryListVO toDictionaryListVO(Dictionary record);

    DictionaryDetailVO toDictionaryDetailVO(Dictionary record);

    DictionaryItemPageVO toDictionaryItemPageVO(DictionaryItemPageDTO record);

    DictionaryItemDetailVO toDictionaryItemDetailVO(DictionaryItem record);

    DictionaryItemExportDTO toDictionaryItemExportDTO(DictionaryItemPageDTO record);
}
