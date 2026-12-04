package com.wd.system.basic.domain.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "字典列表记录")
public class DictionaryListVO {

    @Schema(description = "主键ID")
    private Long id;

    @Schema(description = "字典编码")
    private String code;

    @Schema(description = "字典描述")
    private String desc;

    @Schema(description = "字典类型", allowableValues = {"BUILT_IN", "NORMAL"})
    private String type;

    @Schema(description = "备注")
    private String remark;
}
