package com.wd.system.basic.domain.dto;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;
import org.apache.fesod.sheet.annotation.ExcelProperty;
import org.apache.fesod.sheet.annotation.write.style.*;
import org.apache.fesod.sheet.enums.BooleanEnum;
import org.apache.fesod.sheet.enums.poi.FillPatternTypeEnum;

import java.time.LocalDateTime;

@Getter
@Setter
@ToString
@HeadRowHeight(30)
@ContentRowHeight(20)
@HeadStyle(fillPatternType = FillPatternTypeEnum.SOLID_FOREGROUND, fillForegroundColor = 30)
@HeadFontStyle(fontHeightInPoints = 12, fontName = "微软雅黑", bold = BooleanEnum.FALSE, color = 1)
@ContentFontStyle(fontHeightInPoints = 12, fontName = "微软雅黑 Light")
public class DictionaryItemExportDTO {

    @ExcelProperty("字典编码")
    @ColumnWidth(20)
    private String dictionaryCode;

    @ExcelProperty("字典描述")
    @ColumnWidth(20)
    private String dictionaryDesc;

    @ExcelProperty("字典明细编码")
    @ColumnWidth(20)
    private String itemCode;

    @ExcelProperty("字典明细描述")
    @ColumnWidth(20)
    private String itemDesc;

    @ExcelProperty("状态")
    @ColumnWidth(15)
    private String statusDesc;

    @ExcelProperty("排序")
    @ColumnWidth(15)
    private Integer sortNumber;

    @ExcelProperty("备注")
    @ColumnWidth(20)
    private String remark;

    @ExcelProperty("创建人")
    @ColumnWidth(20)
    private String createUserName;

    @ExcelProperty("更新人")
    @ColumnWidth(20)
    private String updateUserName;

    @ExcelProperty("创建时间")
    @ColumnWidth(25)
    private LocalDateTime createTime;

    @ExcelProperty("更新时间")
    @ColumnWidth(25)
    private LocalDateTime updateTime;
}
