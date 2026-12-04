package com.wd.system.basic.domain.dto;

import com.wd.common.core.objectcompare.ObjectCompare;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "字典覆盖编辑参数，备注未传或为 null 时写入空字符串")
public class DictionaryUpdateDTO {
    @Schema(description = "主键ID")
    @NotNull(message = "主键ID不能为空")
    @Positive(message = "主键ID必须为正数")
    private Long id;

    @Schema(description = "描述")
    @NotBlank(message = "字典描述不能为空")
    @Size(max = 2000, message = "描述不能超过2000个字符")
    @ObjectCompare("字典描述")
    private String desc;

    @Schema(description = "备注")
    @Size(max = 2000, message = "备注不能超过2000个字符")
    @ObjectCompare("备注")
    private String remark;

}
