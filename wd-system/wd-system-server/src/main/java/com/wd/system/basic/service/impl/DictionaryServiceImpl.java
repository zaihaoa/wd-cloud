package com.wd.system.basic.service.impl;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.wd.common.core.constants.CommonConstant;
import com.wd.common.core.model.*;
import com.wd.common.core.objectcompare.ObjectCompareCustom;
import com.wd.common.core.objectcompare.ObjectCompareUtil;
import com.wd.common.core.util.AssertUtil;
import com.wd.common.core.util.CodeDescEnumUtil;
import com.wd.common.excel.handler.CellSelector;
import com.wd.common.excel.util.ExcelHelper;
import com.wd.common.excel.valid.ExcelValidator;
import com.wd.common.excel.valid.ExcelValidatorOptional;
import com.wd.common.excel.valid.ValidResult;
import com.wd.common.mybatisplus.PageUtil;
import com.wd.common.redis.CacheRegion;
import com.wd.common.redis.util.RedisHelper;
import com.wd.system.basic.convert.DictionaryConverter;
import com.wd.system.basic.domain.dto.*;
import com.wd.system.basic.domain.entity.Dictionary;
import com.wd.system.basic.domain.entity.DictionaryItem;
import com.wd.system.basic.domain.enums.CommonLogBusinessTypeEnum;
import com.wd.system.basic.domain.enums.DictionaryStatusEnum;
import com.wd.system.basic.domain.enums.DictionaryTypeEnum;
import com.wd.system.basic.domain.enums.UserStatusEnum;
import com.wd.system.basic.domain.vo.DictionaryDetailVO;
import com.wd.system.basic.domain.vo.DictionaryItemDetailVO;
import com.wd.system.basic.domain.vo.DictionaryItemPageVO;
import com.wd.system.basic.domain.vo.DictionaryListVO;
import com.wd.system.basic.mapper.DictionaryItemMapper;
import com.wd.system.basic.mapper.DictionaryMapper;
import com.wd.system.basic.service.CommonLogService;
import com.wd.system.basic.service.DictionaryService;
import com.wd.system.basic.service.UserService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DictionaryServiceImpl extends ServiceImpl<DictionaryMapper, Dictionary> implements DictionaryService {

    @Resource
    private DictionaryConverter dictionaryConverter;
    @Resource
    private DictionaryItemMapper dictionaryItemMapper;
    @Resource
    private CommonLogService commonLogService;
    @Resource
    private UserService userService;
    @Resource
    private RedisHelper redisHelper;
    @Resource
    private ExcelHelper excelHelper;

    @Override
    public List<DictionaryListVO> listDictionaries() {
        return baseMapper.selectList(Wrappers.<Dictionary>lambdaQuery()
                        .select(Dictionary::getId, Dictionary::getCode, Dictionary::getDesc,
                                Dictionary::getType, Dictionary::getRemark)
                        .orderByAsc(Dictionary::getId))
                .stream()
                .map(dictionaryConverter::toDictionaryListVO)
                .toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long addDictionary(DictionaryAddDTO param) {
        log.info("新增字典,参数:{}", JsonMapper.shared().writeValueAsString(param));
        String code = param.getCode();
        String desc = param.getDesc();
        AssertUtil.isTrue(!baseMapper.exists(Wrappers.<Dictionary>lambdaQuery().eq(Dictionary::getCode, code)), "字典编码已存在");

        Dictionary record = new Dictionary();
        long id = IdWorker.getId();
        record.setId(id);
        record.setCode(code);
        record.setDesc(desc);
        record.setType(DictionaryTypeEnum.NORMAL.getCode());
        record.setRemark(Objects.requireNonNullElse(param.getRemark(), ""));
        record.setDeleteFlag(CommonConstant.NOT_DELETE_FLAG);

        AssertUtil.isTrue(baseMapper.insert(record) == 1, "新增字典失败");

        addDictionaryLog(id, "新增", "新增字典：" + codeDescJoinShow(code, desc));

        return id;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateDictionary(DictionaryUpdateDTO param) {
        log.info("更新字典,参数:{}", JsonMapper.shared().writeValueAsString(param));

        Dictionary record = getRequiredDictionary(param.getId());

        String compareLog = ObjectCompareUtil.compareLog(record, param);

        baseMapper.update(new Dictionary(), Wrappers.<Dictionary>lambdaUpdate()
                .set(Dictionary::getDesc, param.getDesc())
                .set(Dictionary::getRemark, Objects.requireNonNullElse(param.getRemark(), ""))
                .eq(Dictionary::getId, record.getId()));

        if (StringUtils.isNotBlank(compareLog)) {
            addDictionaryLog(record.getId(), "编辑", compareLog);
        }

        // 清除缓存
        clearDictionaryCacheAfterCommit(record.getCode());

        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDictionaryById(IdDTO param) {
        log.info("删除字典,参数:{}", JsonMapper.shared().writeValueAsString(param));
        Dictionary record = getRequiredDictionary(param.getId());
        AssertUtil.isTrue(!DictionaryTypeEnum.BUILT_IN.getCode().equals(record.getType()), "内置字典不允许删除");
        String code = record.getCode();

        long itemCount = dictionaryItemMapper.selectCount(Wrappers.<DictionaryItem>lambdaQuery()
                .eq(DictionaryItem::getDictionaryCode, code));
        AssertUtil.isTrue(itemCount == 0, "请先删除该字典下的明细");

        // 传入实体以触发更新人自动填充，更新时间由数据库更新。
        int rows = baseMapper.update(new Dictionary(), Wrappers.<Dictionary>lambdaUpdate()
                .set(Dictionary::getDeleteFlag, record.getId())
                .eq(Dictionary::getId, record.getId())
                .ne(Dictionary::getType, DictionaryTypeEnum.BUILT_IN.getCode()));
        AssertUtil.isTrue(rows == 1, "删除字典失败");

        addDictionaryLog(record.getId(), "删除", "删除字典：" + codeDescJoinShow(record.getCode(), record.getDesc()));

        // 清除缓存
        clearDictionaryCacheAfterCommit(code);
        return true;
    }

    @Override
    public DictionaryDetailVO detail(Long id) {
        Dictionary record = baseMapper.selectById(id);
        if (Objects.isNull(record)) {
            return null;
        }
        return dictionaryConverter.toDictionaryDetailVO(record);
    }

    @Override
    public PageInfo<DictionaryItemPageVO> itemPageList(DictionaryItemPageParamDTO pageParam) {
        int count = dictionaryItemMapper.pageCount(pageParam);
        if (count == 0) {
            return PageUtil.buildPageInfo(pageParam);
        }

        List<DictionaryItemPageDTO> records = dictionaryItemMapper.pageList(pageParam);
        Map<Long, String> userIdNameMap = userService.getUserIdNameMap();

        return PageUtil.buildPageInfo(pageParam, count, records, record -> {
            DictionaryItemPageVO vo = dictionaryConverter.toDictionaryItemPageVO(record);
            vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(DictionaryStatusEnum.class, vo.getStatus()));
            vo.setCreateUserName(userIdNameMap.get(vo.getCreateUserId()));
            vo.setUpdateUserName(userIdNameMap.get(vo.getUpdateUserId()));
            return vo;
        });
    }

    @Override
    public ExportResult exportItemPageList(DictionaryItemPageParamDTO pageParam) {
        log.info("导出参数:{}", JsonMapper.shared().writeValueAsString(pageParam));

        return excelHelper.exportPageSingleSheet(
                "字典明细",
                "字典明细",
                pageParam,
                dictionaryItemMapper::pageCount,
                this::convertDictionaryItemExportDTOList,
                DictionaryItemExportDTO.class
        );
    }

    private List<DictionaryItemExportDTO> convertDictionaryItemExportDTOList(DictionaryItemPageParamDTO pageParam) {

        List<DictionaryItemPageDTO> records = dictionaryItemMapper.pageList(pageParam);

        Map<Long, String> userIdNameMap = userService.getUserIdNameMap();

        Map<String, String> dictionaryCodeDescMap = baseMapper
                .selectList(Wrappers.<Dictionary>lambdaQuery()
                        .in(Dictionary::getCode, records.stream().map(DictionaryItemPageDTO::getDictionaryCode).collect(Collectors.toSet()))
                        .select(Dictionary::getCode, Dictionary::getDesc))
                .stream()
                .collect(Collectors.toMap(Dictionary::getCode, Dictionary::getDesc));

        return records
                .stream()
                .map(record -> {
                    DictionaryItemExportDTO vo = dictionaryConverter.toDictionaryItemExportDTO(record);
                    vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, record.getStatus()));

                    vo.setDictionaryDesc(dictionaryCodeDescMap.get(record.getDictionaryCode()));

                    vo.setCreateUserName(userIdNameMap.get(record.getCreateUserId()));
                    vo.setUpdateUserName(userIdNameMap.get(record.getUpdateUserId()));

                    return vo;
                })
                .toList();
    }

    @Override
    public ExportResult importDictionaryItemTemplate() {
        List<CellSelector> cellSelectors = Lists.newArrayList();
        cellSelectors.add(new CellSelector("statusDesc", List.of(DictionaryStatusEnum.ENABLED.getDesc(), DictionaryStatusEnum.DISABLED.getDesc())));

        // 生成错误文件
        return excelHelper.exportSingleSheet(
                "字典明细导入模版",
                "字典明细",
                DictionaryItemImportDTO.class,
                null,
                List.of(CommonConstant.EXCEL_ERROR_MASSAGE),
                cellSelectors);
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public ImportResult<Void> importDictionaryItem(DictionaryItemImportParam param) {
        log.info("导入字典明细,参数:{}", JsonMapper.shared().writeValueAsString(param));

        String dictionaryCode = param.getDictionaryCode();
        Dictionary dictionary = getByDictionaryCodeAssertExist(dictionaryCode);

        List<DictionaryItemImportDTO> excelDataList = excelHelper.readExcelData(param, DictionaryItemImportDTO.class, Set.of(CommonConstant.EXCEL_ERROR_MASSAGE));
        if (CollUtil.isEmpty(excelDataList)) {
            return ImportResult.emptyImportResult();
        }

        // 新增的数据
        List<DictionaryItem> addRecords = Lists.newArrayList();
        // 更新的数据
        List<DictionaryItemUpdateDTO> updateRecords = Lists.newArrayList();
        // 有错误提示的数据
        List<DictionaryItemImportDTO> errorRecords = Lists.newArrayList();

        // 字典明细
        List<DictionaryItem> dictionaryItems = dictionaryItemMapper
                .selectList(Wrappers.<DictionaryItem>lambdaQuery().eq(DictionaryItem::getDictionaryCode, dictionaryCode));
        Map<String, DictionaryItem> dictionaryItemCodeMap = dictionaryItems
                .stream()
                .collect(Collectors.toMap(DictionaryItem::getItemCode, Function.identity()));
        Map<Long, DictionaryItem> dictionaryItemIdMap = dictionaryItems
                .stream()
                .collect(Collectors.toMap(DictionaryItem::getId, Function.identity()));

        for (DictionaryItemImportDTO excelData : excelDataList) {
            // excel校验器
            ExcelValidator<DictionaryItemImportDTO> excelValidator = new ExcelValidator<>(excelData);
            // 错误信息
            List<String> errorList = excelValidator.getErrorList();

            // 字典明细编码
            ValidResult<String> itemCodeValid = excelValidator.validString(DictionaryItemImportDTO::getItemCode);

            // 字典明细描述
            ValidResult<String> itemDescValid = excelValidator.validString(DictionaryItemImportDTO::getItemDesc);

            // 状态
            ValidResult<String> statusDescValid = excelValidator.validString(DictionaryItemImportDTO::getStatusDesc,
                    ExcelValidatorOptional.of(List.of(DictionaryStatusEnum.ENABLED.getDesc(), DictionaryStatusEnum.DISABLED.getDesc())));

            // 排序
            ValidResult<Integer> sortNumberValid = excelValidator.validInt(DictionaryItemImportDTO::getSortNumber);

            // 备注
            ValidResult<String> remarkValid = excelValidator.validString(DictionaryItemImportDTO::getRemark);

            if (CollUtil.isNotEmpty(errorList)) {
                // 失败
                excelData.setErrorMessage(CollUtil.join(errorList, "，"));
                errorRecords.add(excelData);
            } else {
                // 成功
                String itemCode = itemCodeValid.getValue();
                String itemDesc = itemDescValid.getValue();
                Integer sortNumber = Objects.requireNonNullElse(sortNumberValid.getValue(), 0);
                String status = CodeDescEnumUtil.getCodeByDesc(DictionaryStatusEnum.class, statusDescValid.getValue());
                String remark = Objects.requireNonNullElse(remarkValid.getValue(), "");

                DictionaryItem dictionaryItem = dictionaryItemCodeMap.get(itemCode);
                if (Objects.isNull(dictionaryItem)) {
                    // 新增
                    DictionaryItem record = new DictionaryItem();
                    record.setId(IdWorker.getId());
                    record.setDictionaryCode(dictionaryCode);
                    record.setItemCode(itemCode);
                    record.setItemDesc(itemDesc);
                    record.setSortNumber(sortNumber);
                    record.setStatus(status);
                    record.setRemark(remark);
                    record.setDeleteFlag(CommonConstant.NOT_DELETE_FLAG);
                    addRecords.add(record);
                } else {
                    // 更新
                    DictionaryItemUpdateDTO updateDTO = new DictionaryItemUpdateDTO();
                    updateDTO.setId(dictionaryItem.getId());
                    updateDTO.setItemDesc(itemDesc);
                    updateDTO.setSortNumber(sortNumber);
                    updateDTO.setStatus(status);
                    updateDTO.setRemark(remark);
                    updateRecords.add(updateDTO);
                }
            }
        }

        // 导入结果
        ImportResult<Void> importResult = ImportResult.<Void>builder()
                .importSuccess(CollUtil.isEmpty(errorRecords))
                .totalCount(excelDataList.size())
                .successCount(addRecords.size() + updateRecords.size())
                .errorCount(errorRecords.size())
                .build();

        // 日志
        List<CommonLogAddDTO> allLogs = Lists.newArrayList();

        if (CollUtil.isNotEmpty(addRecords)) {
            dictionaryItemMapper.insertBatchSomeColumn(addRecords);

            // 日志
            for (DictionaryItem addRecord : addRecords) {
                allLogs.add(buildDictionaryLog(dictionary.getId(), "新增", "导入字典明细：" + codeDescJoinShow(addRecord.getItemCode(), addRecord.getItemDesc())));
            }
        }

        if (CollUtil.isNotEmpty(updateRecords)) {
            for (DictionaryItemUpdateDTO updateRecord : updateRecords) {
                DictionaryItem dictionaryItem = dictionaryItemIdMap.get(updateRecord.getId());

                String compareLog = ObjectCompareUtil.compareLog(dictionaryItem, updateRecord,
                        ObjectCompareCustom.<DictionaryItemUpdateDTO, String>of(DictionaryItemUpdateDTO::getStatus,
                                value -> CodeDescEnumUtil.getDescByCode(DictionaryStatusEnum.class, value)));

                dictionaryItemMapper.update(new DictionaryItem(), Wrappers.<DictionaryItem>lambdaUpdate()
                        .set(DictionaryItem::getItemDesc, updateRecord.getItemDesc())
                        .set(DictionaryItem::getSortNumber, updateRecord.getSortNumber())
                        .set(DictionaryItem::getStatus, updateRecord.getStatus())
                        .set(DictionaryItem::getRemark, updateRecord.getRemark())
                        .eq(DictionaryItem::getId, updateRecord.getId()));

                // 日志
                if (StringUtils.isNotBlank(compareLog)) {
                    allLogs.add(buildDictionaryLog(dictionary.getId(), "编辑", compareLog));
                }
            }
        }

        if (CollUtil.isNotEmpty(allLogs)) {

            AssertUtil.isTrue(commonLogService.batchAddLog(allLogs), "写入字典明细操作日志失败");

            clearDictionaryCacheAfterCommit(dictionaryCode);
        }

        if (CollUtil.isNotEmpty(errorRecords)) {
            List<CellSelector> cellSelectors = Lists.newArrayList();
            cellSelectors.add(new CellSelector("statusDesc", List.of(DictionaryStatusEnum.ENABLED.getDesc(), DictionaryStatusEnum.DISABLED.getDesc())));

            // 生成错误文件
            ExportResult exportResult = excelHelper.exportSingleSheet(
                    "字典明细导入错误信息",
                    "字典明细",
                    DictionaryItemImportDTO.class,
                    errorRecords,
                    null,
                    cellSelectors);

            importResult.setErrorFileName(exportResult.getFileName());
            importResult.setErrorFileLink(exportResult.getFileLink());
            return importResult;
        }

        return importResult;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long addDictionaryItem(DictionaryItemAddDTO param) {
        log.info("新增字典明细,参数:{}", JsonMapper.shared().writeValueAsString(param));

        String dictionaryCode = param.getDictionaryCode();
        Dictionary dictionary = getByDictionaryCodeAssertExist(dictionaryCode);

        String itemCode = param.getItemCode();
        String itemDesc = param.getItemDesc();

        boolean exists = dictionaryItemMapper.exists(Wrappers.<DictionaryItem>lambdaQuery()
                .eq(DictionaryItem::getDictionaryCode, dictionaryCode)
                .eq(DictionaryItem::getItemCode, itemCode));
        AssertUtil.isTrue(!exists, "同一字典下的明细编码已存在");

        DictionaryItem record = new DictionaryItem();
        long id = IdWorker.getId();
        record.setId(id);
        record.setDictionaryCode(dictionaryCode);
        record.setItemCode(itemCode);
        record.setItemDesc(itemDesc);
        record.setSortNumber(Objects.requireNonNullElse(param.getSortNumber(), 0));
        record.setStatus(DictionaryStatusEnum.ENABLED.getCode());
        record.setRemark(Objects.requireNonNullElse(param.getRemark(), ""));
        record.setDeleteFlag(CommonConstant.NOT_DELETE_FLAG);

        AssertUtil.isTrue(dictionaryItemMapper.insert(record) == 1, "新增字典明细失败");

        addDictionaryLog(dictionary.getId(), "新增", "新增字典明细：" + codeDescJoinShow(itemCode, itemDesc));

        // 清除缓存
        clearDictionaryCacheAfterCommit(dictionaryCode);

        return id;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateDictionaryItem(DictionaryItemUpdateDTO param) {
        log.info("编辑字典明细,参数:{}", JsonMapper.shared().writeValueAsString(param));

        DictionaryItem record = dictionaryItemMapper.selectById(param.getId());
        AssertUtil.notNull(record, "字典明细不存在或已删除");

        Dictionary dictionary = getByDictionaryCodeAssertExist(record.getDictionaryCode());

        String compareLog = ObjectCompareUtil.compareLog(record, param,
                ObjectCompareCustom.<DictionaryItemUpdateDTO, String>of(DictionaryItemUpdateDTO::getStatus,
                        value -> CodeDescEnumUtil.getDescByCode(DictionaryStatusEnum.class, value)));

        dictionaryItemMapper.update(new DictionaryItem(), Wrappers.<DictionaryItem>lambdaUpdate()
                .set(DictionaryItem::getItemDesc, param.getItemDesc())
                .set(DictionaryItem::getSortNumber, param.getSortNumber())
                .set(DictionaryItem::getStatus, param.getStatus())
                .set(DictionaryItem::getRemark, Objects.requireNonNullElse(param.getRemark(), ""))
                .eq(DictionaryItem::getId, record.getId()));

        if (StringUtils.isNotBlank(compareLog)) {
            addDictionaryLog(dictionary.getId(), "编辑", compareLog);
        }

        // 清除缓存
        clearDictionaryCacheAfterCommit(record.getDictionaryCode());

        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean batchUpdateDictionaryItemStatus(DictionaryBatchUpdateStatusDTO param) {
        log.info("批量更新字典明细状态,参数:{}", JsonMapper.shared().writeValueAsString(param));
        List<Long> ids = validateBatchStatusUpdate(param);
        String status = param.getStatus();
        List<DictionaryItem> records = dictionaryItemMapper.selectByIds(ids);
        AssertUtil.isTrue(records.size() == ids.size(), "部分字典明细不存在或已删除");

        List<DictionaryItem> changedRecords = records.stream()
                .filter(record -> !status.equals(record.getStatus()))
                .toList();
        if (changedRecords.isEmpty()) {
            return true;
        }

        List<Long> changedIds = changedRecords.stream().map(DictionaryItem::getId).toList();
        int rows = dictionaryItemMapper.update(new DictionaryItem(), Wrappers.<DictionaryItem>lambdaUpdate()
                .set(DictionaryItem::getStatus, status)
                .in(DictionaryItem::getId, changedIds)
                .ne(DictionaryItem::getStatus, status));
        AssertUtil.isTrue(rows == changedIds.size(), "批量更新字典明细状态失败");

        List<String> dictionaryCodeList = records.stream().map(DictionaryItem::getDictionaryCode).distinct().toList();
        Map<String, Long> dictionaryCodeIdMap = getDictionaryCodeIdMap(dictionaryCodeList);

        String operation = CodeDescEnumUtil.getDescByCode(DictionaryStatusEnum.class, status);
        List<CommonLogAddDTO> logs = changedRecords.stream()
                .map(record -> buildDictionaryLog(
                        dictionaryCodeIdMap.get(record.getDictionaryCode()),
                        "修改状态",
                        operation + "字典明细：" + codeDescJoinShow(record.getItemCode(), record.getItemDesc())))
                .toList();
        AssertUtil.isTrue(commonLogService.batchAddLog(logs), "写入字典明细操作日志失败");

        changedRecords.stream().map(DictionaryItem::getDictionaryCode).distinct().forEach(this::clearDictionaryCacheAfterCommit);
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteDictionaryItemsByIds(IdsDTO param) {
        log.info("删除字典明细,参数:{}", JsonMapper.shared().writeValueAsString(param));

        List<Long> requestedIds = param.getIds();
        AssertUtil.notEmpty(requestedIds, "明细ID不能为空");
        AssertUtil.isTrue(requestedIds.stream().allMatch(id -> id != null && id > 0), "明细ID必须为正数");

        List<Long> ids = requestedIds.stream().distinct().toList();
        List<DictionaryItem> records = dictionaryItemMapper.selectByIds(ids);
        AssertUtil.isTrue(records.size() == ids.size(), "字典明细不存在或已删除");

        // 传入实体以触发更新人自动填充，更新时间由数据库更新。
        int rows = dictionaryItemMapper.update(new DictionaryItem(), Wrappers.<DictionaryItem>lambdaUpdate()
                .setSql("`delete_flag` = `id`")
                .in(DictionaryItem::getId, ids));
        AssertUtil.isTrue(rows == ids.size(), "删除字典明细失败");

        List<String> dictionaryCodeList = records.stream().map(DictionaryItem::getDictionaryCode).distinct().toList();
        Map<String, Long> dictionaryCodeIdMap = getDictionaryCodeIdMap(dictionaryCodeList);

        List<CommonLogAddDTO> logs = records
                .stream()
                .map(record -> buildDictionaryLog(dictionaryCodeIdMap.get(record.getDictionaryCode()), "删除", "删除字典明细：" + codeDescJoinShow(record.getItemCode(), record.getItemDesc())))
                .toList();
        AssertUtil.isTrue(commonLogService.batchAddLog(logs), "写入字典明细操作日志失败");
        return true;
    }

    @Override
    public DictionaryItemDetailVO itemDetail(Long id) {
        DictionaryItem record = dictionaryItemMapper.selectById(id);
        if (Objects.isNull(record)) {
            return null;
        }
        DictionaryItemDetailVO vo = dictionaryConverter.toDictionaryItemDetailVO(record);
        vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(DictionaryStatusEnum.class, vo.getStatus()));
        return vo;
    }

    /**
     * 查询待编辑或删除的字典，记录不存在或已删除时报错。
     */
    private Dictionary getRequiredDictionary(Long id) {
        Dictionary record = baseMapper.selectById(id);
        AssertUtil.notNull(record, "字典不存在或已删除");
        return record;
    }

    /**
     * 校验批量状态更新参数，返回去重后的目标 ID。
     */
    private List<Long> validateBatchStatusUpdate(DictionaryBatchUpdateStatusDTO param) {
        List<Long> ids = param.getIds();
        AssertUtil.notEmpty(ids, "ID列表不能为空");
        AssertUtil.isTrue(ids.stream().allMatch(id -> id != null && id > 0), "ID必须为正数");
        AssertUtil.isTrue(CodeDescEnumUtil.isExist(DictionaryStatusEnum.class, param.getStatus()), "状态必须为ENABLED或DISABLED");
        return ids.stream().distinct().toList();
    }

    /**
     * 在字典写入事务中记录操作日志，日志写入失败时回滚。
     */
    private void addDictionaryLog(Long id, String operation, String content) {
        AssertUtil.isTrue(commonLogService.addLog(buildDictionaryLog(id, operation, content)), "写入字典操作日志失败");
    }

    /**
     * 构建字典操作日志。
     */
    private CommonLogAddDTO buildDictionaryLog(Long id, String operation, String content) {
        return CommonLogAddDTO.builder()
                .businessType(CommonLogBusinessTypeEnum.DICTIONARY.getCode())
                .businessKey(String.valueOf(id))
                .operationType(operation)
                .content(content)
                .build();
    }

    /**
     * 获取字典编码和ID映射关系
     * @param dictionaryCodeList 字典编码集合
     */
    private Map<String, Long> getDictionaryCodeIdMap(List<String> dictionaryCodeList) {
        return baseMapper
                .selectList(Wrappers.<Dictionary>lambdaQuery()
                        .in(Dictionary::getCode, dictionaryCodeList)
                        .select(Dictionary::getId, Dictionary::getCode))
                .stream()
                .collect(Collectors.toMap(Dictionary::getCode, Dictionary::getId));
    }

    /**
     * 拼接编码和描述
     * @param code 编码
     * @param desc 描述
     */
    private String codeDescJoinShow(String code, String desc) {
        return "%s（%s）".formatted(code, desc);
    }

    /**
     * 拼接字典编码和字典明细编码
     * @param dictionaryCode 字典编码
     * @param dictionaryItemCode 字典明细编码
     */
    private String dictionaryItemKey(String dictionaryCode, String dictionaryItemCode) {
        return "%s_%s".formatted(dictionaryCode, dictionaryItemCode);
    }

    /**
     * 提交事务后清除缓存
     * @param dictionaryCode 字典编码
     */
    private void clearDictionaryCacheAfterCommit(String dictionaryCode) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            clearDictionaryCache(dictionaryCode);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                clearDictionaryCache(dictionaryCode);
            }
        });
    }

    /**
     * 清除缓存
     * @param dictionaryCode 字典编码
     */
    private void clearDictionaryCache(String dictionaryCode) {
        redisHelper.deleteByCacheRegion(CacheRegion.DICTIONARY, dictionaryCode);
    }

    @Override
    public Dictionary getByDictionaryCode(String dictionaryCode) {
        if (StringUtils.isBlank(dictionaryCode)) {
            return null;
        }
        return baseMapper.selectOne(Wrappers.<Dictionary>lambdaQuery()
                .eq(Dictionary::getCode, dictionaryCode));
    }

    @Override
    public Dictionary getByDictionaryCodeAssertExist(String dictionaryCode) {
        Dictionary dictionary = getByDictionaryCode(dictionaryCode);
        AssertUtil.notNull(dictionary, "字典不存在");
        return dictionary;
    }

    @Override
    public Map<String, String> getDictionaryItemCodeDescMap(String dictionaryCode) {
        if (StringUtils.isBlank(dictionaryCode)) {
            return Maps.newHashMap();
        }

        Map<String, String> cache = redisHelper.get(CacheRegion.DICTIONARY, dictionaryCode, new TypeReference<>() {
        });

        if (Objects.nonNull(cache)) {
            return cache;
        }

        // 字典明细编码和描述
        Map<String, String> resultMap = dictionaryItemMapper
                .selectList(Wrappers.<DictionaryItem>lambdaQuery()
                        .eq(DictionaryItem::getDictionaryCode, dictionaryCode)
                        .select(DictionaryItem::getItemCode, DictionaryItem::getItemDesc))
                .stream()
                .collect(Collectors.toMap(DictionaryItem::getItemCode, DictionaryItem::getItemDesc));

        redisHelper.setEx(CacheRegion.DICTIONARY, dictionaryCode, resultMap, 5, TimeUnit.DAYS);

        return resultMap;
    }
}
