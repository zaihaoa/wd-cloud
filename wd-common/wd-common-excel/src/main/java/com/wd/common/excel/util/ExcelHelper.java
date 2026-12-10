package com.wd.common.excel.util;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DatePattern;
import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.io.FileUtil;
import com.wd.common.core.enums.ExportTypeEnum;
import com.wd.common.core.exception.PromptException;
import com.wd.common.core.model.BaseExportQuery;
import com.wd.common.core.model.ExportResult;
import com.wd.common.core.model.ImportParam;
import com.wd.common.core.util.ExportUtil;
import com.wd.common.excel.dto.ExcelSheetExport;
import com.wd.common.excel.handler.CellSelector;
import com.wd.common.excel.handler.CellSelectorSheetWriteHandler;
import com.wd.common.excel.listener.ExcelReadListener;
import com.wd.common.oss.model.OssFileLinkVO;
import com.wd.common.oss.service.OssClientService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.compress.utils.Lists;
import org.apache.fesod.sheet.ExcelWriter;
import org.apache.fesod.sheet.FesodSheet;
import org.apache.fesod.sheet.annotation.ExcelProperty;
import org.apache.fesod.sheet.write.builder.ExcelWriterBuilder;
import org.apache.fesod.sheet.write.builder.ExcelWriterSheetBuilder;
import org.apache.fesod.sheet.write.metadata.WriteSheet;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;

/**
 *
 *
 * @author huangwenda
 * @date 2025/10/30 14:35
 **/
@Slf4j
@Component
public class ExcelHelper {

    @Resource
    private OssClientService ossClientService;

    /**
     * 读取Excel数据
     *
     * @param importParam    导入参数
     * @param excelClass     实体类
     * @return 数据列表
     */
    public <T> List<T> readExcelData(ImportParam importParam, Class<T> excelClass) {
        return readExcelData(importParam, excelClass, null);
    }

    /**
     * 读取Excel数据
     *
     * @param importParam    导入参数
     * @param excelClass     实体类
     * @param excludeFields  需要排除的字段
     * @return 数据列表
     */
    public <T> List<T> readExcelData(ImportParam importParam, Class<T> excelClass, Set<String> excludeFields) {
        log.info("导入参数:{},排除的字段:{}",
                JsonMapper.shared().writeValueAsString(importParam),
                JsonMapper.shared().writeValueAsString(excludeFields));

        String filePath = importParam.getFilePath();
        // 下载文件到临时文件
        File tempFile = FileUtil.createTempFile(".xlsx", true);
        ossClientService.download(tempFile, filePath);

        ExcelReadListener<T> listener = new ExcelReadListener<>(getExcelPropertyNames(excelClass, excludeFields));

        try (InputStream inputStream = Files.newInputStream(tempFile.toPath())) {
            //读取文件
            FesodSheet.read(inputStream, excelClass, listener).sheet().doReadSync();
            // 验证表头
            listener.validateTitle();

            List<T> excelDataList = listener.getDataList();
            log.info("导入数量:{},数据:{}", excelDataList.size(), JsonMapper.shared().writeValueAsString(excelDataList));

            return excelDataList;
        } catch (PromptException e) {
            throw e;
        } catch (Exception e) {
            log.error("文件解析失败", e);
            throw new PromptException("文件解析失败");
        } finally {
            tempFile.deleteOnExit();
        }
    }

    /**
     * 模版导出执行器
     *
     * @param fileName 文件名称
     * @param sheetName sheet名称
     * @param excelClass Excel数据类
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportSingleSheet(String fileName,
                                                                            String sheetName,
                                                                            Class<E> excelClass) {
        return exportSingleSheet(fileName, sheetName, excelClass, null, null, null);
    }

    /**
     * 模版导出执行器
     *
     * @param fileName 文件名称
     * @param sheetName sheet名称
     * @param excelClass Excel数据类
     * @param dataList 数据列表
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportSingleSheet(String fileName,
                                                                            String sheetName,
                                                                            Class<E> excelClass,
                                                                            List<E> dataList) {
        return exportSingleSheet(fileName, sheetName, excelClass, dataList, null, null);
    }

    /**
     * 模版导出执行器
     *
     * @param fileName 文件名称
     * @param sheetName sheet名称
     * @param excelClass Excel数据类
     * @param dataList 数据列表
     * @param excludeFields 需要排除的列字段名
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportSingleSheet(String fileName,
                                                                            String sheetName,
                                                                            Class<E> excelClass,
                                                                            List<E> dataList,
                                                                            List<String> excludeFields) {
        return exportSingleSheet(fileName, sheetName, excelClass, dataList, excludeFields, null);
    }

    /**
     * 模版导出执行器
     *
     * @param fileName 文件名称
     * @param sheetName sheet名称
     * @param excelClass Excel数据类
     * @param dataList 数据列表
     * @param excludeFields 需要排除的列字段名
     * @param cellSelectors 列选择器
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportSingleSheet(String fileName,
                                                                            String sheetName,
                                                                            Class<E> excelClass,
                                                                            List<E> dataList,
                                                                            List<String> excludeFields,
                                                                            List<CellSelector> cellSelectors) {
        // 参数校验
        if (fileName == null || sheetName == null || excelClass == null) {
            throw new IllegalArgumentException("关键参数不能为空");
        }

        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ExcelWriter excelWriter = buildExcelWriter(out, excelClass, cellSelectors)) {

            // 创建sheet
            WriteSheet writeSheet = createWriteSheet(sheetName, excludeFields);

            excelWriter.write(CollUtil.isEmpty(dataList) ? List.of() : dataList, writeSheet);

            excelWriter.finish();

            String finalFileName = fileName + ".xlsx";
            String filePath = ossClientService.uploadTemporary(new ByteArrayInputStream(out.toByteArray()), generateOssPath(finalFileName));

            OssFileLinkVO fileLinkVO = ossClientService.getSignUrl(filePath, 600);

            log.info("生成文件成功,fileName:{},filePath:{}", fileName, filePath);
            return new ExportResult(fileName, fileLinkVO.getFileLink());
        } catch (Exception e) {
            log.error("导出报错", e);
            throw new PromptException("导出失败");
        }
    }

    /**
     * 分页导出执行器,单sheet页
     *
     * @param sheetName sheet名称
     * @param pageParam 分页参数
     * @param pageCountFunction 分页统计函数
     * @param excelDataFunction 分页数据函数
     * @param excelClass Excel数据类
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportPageSingleSheet(String sheetName,
                                                                                T pageParam,
                                                                                Function<T, Integer> pageCountFunction,
                                                                                Function<T, List<E>> excelDataFunction,
                                                                                Class<E> excelClass) {
        return exportPageSingleSheet(sheetName, sheetName, pageParam, pageCountFunction, excelDataFunction, excelClass, null, null);
    }

    /**
     * 分页导出执行器,单sheet页
     *
     * @param sheetName sheet名称
     * @param pageParam 分页参数
     * @param pageCountFunction 分页统计函数
     * @param excelDataFunction 数据转换函数
     * @param excelClass Excel数据类
     * @param excludeFields 需要排除的列字段名
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportPageSingleSheet(String sheetName,
                                                                                T pageParam,
                                                                                Function<T, Integer> pageCountFunction,
                                                                                Function<T, List<E>> excelDataFunction,
                                                                                Class<E> excelClass,
                                                                                List<String> excludeFields) {
        return exportPageSingleSheet(sheetName, sheetName, pageParam, pageCountFunction, excelDataFunction, excelClass, excludeFields, null);
    }

    /**
     * 分页导出执行器,单sheet页
     *
     * @param fileNamePrefix 文件名称前缀
     * @param sheetName sheet名称
     * @param pageParam 分页参数
     * @param pageCountFunction 分页统计函数
     * @param excelDataFunction 数据转换函数
     * @param excelClass Excel数据类
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportPageSingleSheet(String fileNamePrefix,
                                                                                String sheetName,
                                                                                T pageParam,
                                                                                Function<T, Integer> pageCountFunction,
                                                                                Function<T, List<E>> excelDataFunction,
                                                                                Class<E> excelClass) {
        return exportPageSingleSheet(fileNamePrefix, sheetName, pageParam, pageCountFunction, excelDataFunction, excelClass, null, null);
    }

    /**
     * 分页导出执行器,单sheet页
     *
     * @param fileNamePrefix 文件名称前缀
     * @param sheetName sheet名称
     * @param pageParam 分页参数
     * @param pageCountFunction 分页统计函数
     * @param excelDataFunction 分页数据函数
     * @param excelClass Excel数据类
     * @param excludeFields 需要排除的列字段名
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportPageSingleSheet(String fileNamePrefix,
                                                                                String sheetName,
                                                                                T pageParam,
                                                                                Function<T, Integer> pageCountFunction,
                                                                                Function<T, List<E>> excelDataFunction,
                                                                                Class<E> excelClass,
                                                                                List<String> excludeFields) {
        return exportPageSingleSheet(fileNamePrefix, sheetName, pageParam, pageCountFunction, excelDataFunction, excelClass, excludeFields, null);
    }


    /**
     * 分页导出执行器,单sheet页
     *
     * @param fileNamePrefix 文件名称前缀
     * @param sheetName sheet名称
     * @param pageParam 分页参数
     * @param pageCountFunction 分页统计函数
     * @param excelDataFunction 数据转换函数
     * @param excelClass Excel数据类
     * @param excludeFields 需要排除的列字段名
     * @param cellSelectors 列选择器
     * @return 导出结果
     */
    public <T extends BaseExportQuery, R, E> ExportResult exportPageSingleSheet(String fileNamePrefix,
                                                                                String sheetName,
                                                                                T pageParam,
                                                                                Function<T, Integer> pageCountFunction,
                                                                                Function<T, List<E>> excelDataFunction,
                                                                                Class<E> excelClass,
                                                                                List<String> excludeFields,
                                                                                List<CellSelector> cellSelectors) {
        log.info("导出,sheetName:{},查询参数:{},需要排除的列:{}",
                sheetName, JsonMapper.shared().writeValueAsString(pageParam), JsonMapper.shared().writeValueAsString(excludeFields));

        // 参数校验
        if (sheetName == null || pageParam == null || pageCountFunction == null || excelDataFunction == null || excelClass == null) {
            throw new IllegalArgumentException("关键参数不能为空");
        }

        // 导出参数处理
        ExportUtil.pageExportParamValidAndDefaultValue(pageParam);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ExcelWriter excelWriter = buildExcelWriter(out, excelClass, cellSelectors)) {

            // 创建sheet
            WriteSheet writeSheet = createWriteSheet(sheetName, excludeFields);

            // 总记录数
            Integer pageCount = pageCountFunction.apply(pageParam);
            // 当前页码
            int current = pageParam.getCurrent();
            // 每页大小
            int size = pageParam.getSize();
            // 导出类型
            String exportType = pageParam.getExportType();
            // 总页数
            int totalPage = getTotalPage(pageCount, size);
            // 总处理记录数
            int totalRecords = 0;

            if (totalPage == 0) {
                excelWriter.write(new ArrayList<>(), writeSheet);
                log.info("处理进度 - 无数据");
            } else {
                for (int currentPage = current; currentPage <= totalPage; currentPage++) {
                    pageParam.setCurrent(currentPage);

                    // 转换数据
                    List<E> data = Optional.ofNullable(excelDataFunction.apply(pageParam)).orElseGet(ArrayList::new);
                    excelWriter.write(data, writeSheet);

                    totalRecords += data.size();

                    log.info("处理进度 - 当前处理完第{}页,共{}页,已处理{}条,一共{}条", currentPage, totalPage, totalRecords, pageCount);

                    if (!ExportTypeEnum.QUERY_RESULT.getCode().equals(exportType)) {
                        break;
                    }
                }
            }

            excelWriter.finish();

            String fileName = generateFileName(fileNamePrefix);
            String filePath = ossClientService.uploadTemporary(new ByteArrayInputStream(out.toByteArray()), generateOssPath(fileName));

            OssFileLinkVO fileLinkVO = ossClientService.getSignUrl(filePath, 600, fileName);

            log.info("生成文件成功,总记录数:{},fileName:{},filePath:{}", totalRecords, fileName, filePath);
            return new ExportResult(fileName, fileLinkVO.getFileLink());
        } catch (Exception e) {
            log.error("导出报错", e);
            throw new PromptException("导出失败");
        }
    }

    /**
     * 分页导出执行器,多sheet页
     *
     * @param fileNamePrefix 文件名称前缀
     * @param excelSheetExportList sheet参数
     * @return 导出结果
     */
    public <T extends BaseExportQuery, E> ExportResult exportPageMultiSheet(String fileNamePrefix,
                                                                            ExcelSheetExport<T, ?>... excelSheetExportList) {
        log.info("多sheet导出,fileNamePrefix:{},参数:{}", fileNamePrefix, JsonMapper.shared().writeValueAsString(excelSheetExportList));

        for (ExcelSheetExport<T, ?> excelSheetExport : excelSheetExportList) {
            String sheetName = excelSheetExport.getSheetName();
            T pageParam = excelSheetExport.getPageParam();
            Function<T, Integer> pageCountFunction = excelSheetExport.getPageCountFunction();
            Function<T, ? extends List<?>> excelDataFunction = excelSheetExport.getExcelDataFunction();
            Class<?> excelClass = excelSheetExport.getExcelClass();

            // 参数校验
            if (sheetName == null || pageParam == null || pageCountFunction == null || excelDataFunction == null || excelClass == null) {
                throw new IllegalArgumentException("关键参数不能为空");
            }
        }

        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ExcelWriter excelWriter = FesodSheet.write(out).build()) {

            int sheetNum = 1;
            for (ExcelSheetExport<T, ?> excelSheetExport : excelSheetExportList) {
                String sheetName = excelSheetExport.getSheetName();
                T pageParam = excelSheetExport.getPageParam();
                Function<T, Integer> pageCountFunction = excelSheetExport.getPageCountFunction();
                Function<T, ? extends List<?>> excelDataFunction = excelSheetExport.getExcelDataFunction();
                Class<?> excelClass = excelSheetExport.getExcelClass();
                List<String> excludeFields = excelSheetExport.getExcludeFields();
                List<CellSelector> cellSelectors = excelSheetExport.getCellSelectors();

                // 导出参数处理
                ExportUtil.pageExportParamValidAndDefaultValue(pageParam);

                // 创建sheet
                WriteSheet writeSheet = createWriteSheet(sheetName, excelClass, excludeFields, cellSelectors);

                // 总记录数
                Integer pageCount = pageCountFunction.apply(pageParam);
                // 当前页码
                int current = pageParam.getCurrent();
                // 每页大小
                int size = pageParam.getSize();
                // 导出类型
                String exportType = pageParam.getExportType();
                // 总页数
                int totalPage = getTotalPage(pageCount, size);
                // 总处理记录数
                int totalRecords = 0;

                // 数据为空时也需要写入空列表以显示表头
                if (totalPage == 0) {
                    excelWriter.write(new ArrayList<>(), writeSheet);
                    log.info("处理进度 - 第{}个sheet页:{},数据为空,已写入表头", sheetNum, sheetName);
                } else {
                    for (int currentPage = current; currentPage <= totalPage; currentPage++) {
                        pageParam.setCurrent(currentPage);

                        // 分页查询
                        List<?> data = excelDataFunction.apply(pageParam);
                        if (CollUtil.isNotEmpty(data)) {
                            excelWriter.write(data, writeSheet);
                            totalRecords += data.size();
                        }

                        log.info("处理进度 - 第{}个sheet页:{},当前处理完第{}页,共{}页,已处理{}条,一共{}条", sheetNum, sheetName, currentPage, totalPage, totalRecords, pageCount);

                        if (!ExportTypeEnum.QUERY_RESULT.getCode().equals(exportType)) {
                            break;
                        }
                    }
                }

                sheetNum++;
            }

            excelWriter.finish();

            String fileName = generateFileName(fileNamePrefix);
            String filePath = ossClientService.uploadTemporary(new ByteArrayInputStream(out.toByteArray()), generateOssPath(fileName));

            OssFileLinkVO fileLinkVO = ossClientService.getSignUrl(filePath, 600);

            log.info("生成文件成功,fileName:{},filePath:{}", fileName, filePath);
            return new ExportResult(fileName, fileLinkVO.getFileLink());
        } catch (Exception e) {
            log.error("导出报错", e);
            throw new PromptException("导出失败");
        }
    }

    /**
     * 获取Excel属性字段
     *
     * @param clazz          实体类
     * @return 属性名称列表
     */
    public static List<String> getExcelPropertyNames(Class<?> clazz) {
        return getExcelPropertyNames(clazz, null);
    }

    /**
     * 获取Excel属性字段
     *
     * @param clazz          实体类
     * @param excludeFields  需要排除的字段
     * @return 属性名称列表
     */
    public static List<String> getExcelPropertyNames(Class<?> clazz, Set<String> excludeFields) {
        // excel属性名称
        List<String> excelPropertyList = Lists.newArrayList();
        boolean hasExcludeFields = CollUtil.isNotEmpty(excludeFields);

        Field[] declaredFields = clazz.getDeclaredFields();

        for (Field field : declaredFields) {
            ExcelProperty annotation = field.getAnnotation(ExcelProperty.class);
            if (annotation != null) {
                if (hasExcludeFields && excludeFields.contains(field.getName())) {
                    continue;
                }
                excelPropertyList.add(annotation.value()[0]);
            }
        }
        return excelPropertyList;
    }

    private <E> ExcelWriter buildExcelWriter(ByteArrayOutputStream out,
                                             Class<E> excelClass,
                                             List<CellSelector> cellSelectors) {
        ExcelWriterBuilder excelWriterBuilder = FesodSheet.write(out, excelClass);
        if (CollUtil.isNotEmpty(cellSelectors)) {
            excelWriterBuilder.registerWriteHandler(new CellSelectorSheetWriteHandler(cellSelectors));
        }
        return excelWriterBuilder.build();
    }

    private WriteSheet createWriteSheet(String sheetName,
                                        List<String> excludeFields) {
        WriteSheet writeSheet = FesodSheet.writerSheet().sheetName(sheetName).build();
        if (CollUtil.isNotEmpty(excludeFields)) {
            writeSheet.setExcludeColumnFieldNames(excludeFields);
        }
        return writeSheet;
    }

    private <E> WriteSheet createWriteSheet(String sheetName,
                                            Class<E> excelClass,
                                            List<String> excludeFields,
                                            List<CellSelector> cellSelectors) {
        ExcelWriterSheetBuilder writerSheetBuilder = FesodSheet.writerSheet().sheetName(sheetName).head(excelClass);
        if (CollUtil.isNotEmpty(cellSelectors)) {
            writerSheetBuilder.registerWriteHandler(new CellSelectorSheetWriteHandler(cellSelectors));
        }
        if (CollUtil.isNotEmpty(excludeFields)) {
            writerSheetBuilder.excludeColumnFieldNames(excludeFields);
        }
        return writerSheetBuilder.build();
    }

    private String generateFileName(String fileName) {
        return fileName + "-" + LocalDateTimeUtil.format(LocalDateTime.now(), DatePattern.PURE_DATETIME_PATTERN) + ".xlsx";
    }


    private String generateOssPath(String fileName) {
        return "/excel/" + UUID.randomUUID().toString().replace("-", "") + fileName;
    }

    public static int getTotalPage(int total, int size) {
        if (size == 0) {
            return 0;
        } else {
            return total % size == 0 ? total / size : total / size + 1;
        }
    }
}
