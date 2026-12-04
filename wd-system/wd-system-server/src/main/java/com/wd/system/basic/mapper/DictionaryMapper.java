package com.wd.system.basic.mapper;

import com.wd.common.mybatisplus.SuperMapper;
import com.wd.system.basic.domain.entity.Dictionary;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface DictionaryMapper extends SuperMapper<Dictionary> {
}
