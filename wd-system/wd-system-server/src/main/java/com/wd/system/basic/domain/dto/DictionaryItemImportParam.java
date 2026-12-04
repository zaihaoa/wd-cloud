package com.wd.system.basic.domain.dto;

import com.wd.common.core.model.ImportParam;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

/**
 *
 *
 * @author huangwenda
 * @date 2026/11/27 17:04
 **/
@Getter
@Setter
@Schema(description = "字典明细导入参数")
public class DictionaryItemImportParam extends ImportParam {

    @Schema(description = "字典编码")
    @NotBlank(message = "字典编码不能为空")
    private String dictionaryCode;
}
