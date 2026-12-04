package com.wd.system.basic.domain.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Schema(description = "字典明细新增参数")
public class DictionaryItemAddDTO {
    @Schema(description = "字典编码")
    @NotBlank(message = "字典编码不能为空")
    @Size(max = 200, message = "字典编码不能超过200个字符")
    private String dictionaryCode;

    @Schema(description = "明细编码")
    @NotBlank(message = "明细编码不能为空")
    @Size(max = 200, message = "明细编码不能超过200个字符")
    private String itemCode;

    @Schema(description = "明细描述")
    @NotBlank(message = "明细描述不能为空")
    @Size(max = 2000, message = "明细描述不能超过2000个字符")
    private String itemDesc;

    @Schema(description = "显示顺序，越小越优先")
    private Integer sortNumber;

    @Schema(description = "备注")
    @Size(max = 2000, message = "备注不能超过2000个字符")
    private String remark;

}
