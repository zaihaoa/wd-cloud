package com.wd.system.basic.domain.dto;

import com.wd.common.excel.valid.annotations.ValidInt;
import com.wd.common.excel.valid.annotations.ValidString;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.apache.fesod.sheet.annotation.ExcelProperty;
import org.apache.fesod.sheet.annotation.write.style.*;
import org.apache.fesod.sheet.enums.BooleanEnum;
import org.apache.fesod.sheet.enums.poi.FillPatternTypeEnum;

@Getter
@Setter
@ToString
@HeadRowHeight(30)
@ContentRowHeight(20)
@HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 30)
@HeadFontStyle(fontHeightInPoints = 12, fontName = "微软雅黑", bold = BooleanEnum.FALSE, color = 1)
@ContentFontStyle(fontHeightInPoints = 12, fontName = "微软雅黑 Light")
public class DictionaryItemImportDTO {

    @ExcelProperty(value = "错误提示")
    @HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 8)
    @ColumnWidth(25)
    private String errorMessage;

    @ExcelProperty("字典明细编码")
    @HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 10)
    @ValidString(value = "字典明细编码", notBlank = true, maxLength = 200)
    @ColumnWidth(20)
    private String itemCode;

    @ExcelProperty("字典明细描述")
    @ValidString(value = "字典明细描述", notBlank = true, maxLength = 2000)
    @HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 10)
    @ColumnWidth(20)
    private String itemDesc;

    @ExcelProperty("状态")
    @HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 10)
    @ValidString(value = "状态", notBlank = true)
    @ColumnWidth(15)
    private String statusDesc;

    @ExcelProperty("排序")
    @ValidInt(value = "排序")
    @ColumnWidth(15)
    private String sortNumber;

    @ExcelProperty("备注")
    @ValidString(value = "备注", maxLength = 2000)
    @ColumnWidth(20)
    private String remark;
}
