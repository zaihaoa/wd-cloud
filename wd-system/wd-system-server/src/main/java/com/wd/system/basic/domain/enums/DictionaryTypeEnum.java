package com.wd.system.basic.domain.enums;

import com.wd.common.core.model.CodeDescEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum DictionaryTypeEnum implements CodeDescEnum {
    BUILT_IN("BUILT_IN", "内置"),
    NORMAL("NORMAL", "普通"),
    ;

    private final String code;

    private final String desc;
}
