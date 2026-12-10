package com.wd.system.basic.service.impl;

import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.wd.common.core.constants.CommonConstant;
import com.wd.common.core.context.SystemContext;
import com.wd.common.core.model.ExportResult;
import com.wd.common.core.model.IdDTO;
import com.wd.common.core.model.PageInfo;
import com.wd.common.core.model.SelectCombobox;
import com.wd.common.core.objectcompare.ObjectCompareCustom;
import com.wd.common.core.objectcompare.ObjectCompareUtil;
import com.wd.common.core.util.AssertUtil;
import com.wd.common.core.util.CodeDescEnumUtil;
import com.wd.common.core.util.FieldPermissionUtil;
import com.wd.common.core.util.I18nUtil;
import com.wd.common.excel.util.ExcelHelper;
import com.wd.common.mybatisplus.PageUtil;
import com.wd.common.mybatisplus.SuperMapper;
import com.wd.common.redis.CacheRegion;
import com.wd.common.redis.RedisKey;
import com.wd.common.redis.util.RedisHelper;
import com.wd.system.basic.convert.UserConverter;
import com.wd.system.basic.domain.dto.*;
import com.wd.system.basic.domain.entity.Role;
import com.wd.system.basic.domain.entity.User;
import com.wd.system.basic.domain.entity.UserRoleRelevance;
import com.wd.system.basic.domain.enums.*;
import com.wd.system.basic.domain.vo.UserAuthorizePageVO;
import com.wd.system.basic.domain.vo.UserDetailVO;
import com.wd.system.basic.domain.vo.UserInfoVO;
import com.wd.system.basic.domain.vo.UserPageVO;
import com.wd.system.basic.mapper.RoleMapper;
import com.wd.system.basic.mapper.UserMapper;
import com.wd.system.basic.mapper.UserRoleRelevanceMapper;
import com.wd.system.basic.service.CommonLogService;
import com.wd.system.basic.service.MenuService;
import com.wd.system.basic.service.PermissionService;
import com.wd.system.basic.service.UserService;
import com.wd.system.basic.util.UserHelper;
import com.wd.system.system.api.basic.dto.UserPermissionDTO;
import com.wd.system.system.api.basic.vo.UserRoleVO;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.Assert;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.Serializable;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * <p>
 * 用户 服务实现类
 * </p>
 *
 * @author huangwenda
 * @since 2025-07-08
 */
@Slf4j
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {

    private static final Pattern PROFILE_PHONE_PATTERN =
            Pattern.compile("1(?:3[0-9]|4[01456789]|5[012356789]|6[2567]|7[0-8]|8[0-9]|9[012356789])[0-9]{8}");
    private static final Pattern PROFILE_EMAIL_PATTERN =
            Pattern.compile("\\w+([-+.]\\w+)*@\\w+([-.]\\w+)*\\.\\w+([-.]\\w+)*");

    @Resource
    private UserConverter userConverter;
    @Resource
    private RedisHelper redisHelper;
    @Resource
    private CommonLogService commonLogService;
    @Resource
    private RoleMapper roleMapper;
    @Resource
    private UserRoleRelevanceMapper userRoleRelevanceMapper;
    @Resource
    private PermissionService permissionService;
    @Resource
    private MenuService menuService;
    @Resource
    private ExcelHelper excelHelper;

    @Override
    public PageInfo<UserPageVO> pageList(UserPageParamDTO pageParam) {

        int count = baseMapper.pageCount(pageParam);
        if (count <= 0) {
            return PageUtil.buildPageInfo(pageParam);
        }

        List<UserPageDTO> dbRecords = baseMapper.pageList(pageParam);

        List<UserPageVO> voRecords = convertUserPageVOList(dbRecords);

        return PageUtil.buildPageInfo(pageParam, count, voRecords);
    }

    @Override
    public ExportResult exportPageList(UserPageParamDTO pageParam) {
        log.info("导出参数:{}", JsonMapper.shared().writeValueAsString(pageParam));

        UserPermissionDTO userPermission = permissionService.getCurrentUserPermission();

        return excelHelper.exportPageSingleSheet(
                "用户列表",
                "用户",
                pageParam,
                baseMapper::pageCount,
                this::convertUserExportDTOList,
                UserExportDTO.class,
                FieldPermissionUtil.notFieldPermissionNames(UserExportDTO.class, userPermission.getAuthFieldPermissionList())
        );
    }

    @Override
    public PageInfo<UserAuthorizePageVO> authorizePage(UserAuthorizePageParamDTO pageParam) {
        Long roleId = pageParam.getRoleId();
        Boolean authorized = pageParam.getAuthorized();
        AssertUtil.isTrue(roleId != null && roleId > 0, "角色ID必须为正数");
        AssertUtil.notNull(authorized, "是否授权不能为空");

        Role role = roleMapper.selectById(roleId);
        AssertUtil.notNull(role, "角色不存在或已删除");

        List<String> permissionFlags = Optional.ofNullable(role.getPermissionFlag()).orElse(List.of());
        boolean allUserPermission = permissionFlags.contains(RolePermissionFlagEnum.ALL_PERMISSION.getCode())
                || permissionFlags.contains(RolePermissionFlagEnum.ALL_DATA_USER_PERMISSION.getCode());
        if (allUserPermission && !authorized) {
            return PageUtil.buildPageInfo(pageParam);
        }

        int count = baseMapper.authorizePageCount(pageParam, allUserPermission);
        if (count <= 0) {
            return PageUtil.buildPageInfo(pageParam);
        }

        List<UserAuthorizePageVO> records = baseMapper.authorizePageList(pageParam, allUserPermission)
                .stream()
                .map(record -> {
                    UserAuthorizePageVO vo = userConverter.toUserAuthorizePageVO(record);
                    vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, vo.getStatus()));
                    return vo;
                })
                .toList();
        return PageUtil.buildPageInfo(pageParam, count, records);
    }

    private List<UserExportDTO> convertUserExportDTOList(UserPageParamDTO pageParam) {

        List<UserPageDTO> records = baseMapper.pageList(pageParam);

        Map<Long, String> userIdNameMap = getUserIdNameMap();
        Map<Long, List<UserRoleVO>> userRoleMap = getUserRoleMap(records.stream().map(UserPageDTO::getId).toList());

        return records
                .stream()
                .map(record -> {
                    UserExportDTO vo = userConverter.toUserExportDTO(record);
                    vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, record.getStatus()));

                    vo.setCreateUserName(userIdNameMap.get(record.getCreateUserId()));
                    vo.setUpdateUserName(userIdNameMap.get(record.getUpdateUserId()));

                    String roleNameJoin = userRoleMap.getOrDefault(record.getId(), List.of())
                            .stream()
                            .map(UserRoleVO::getRuleName)
                            .collect(Collectors.joining("、"));
                    vo.setRoleNameJoin(roleNameJoin);

                    return vo;
                })
                .toList();
    }

    private List<UserPageVO> convertUserPageVOList(List<UserPageDTO> dbRecords) {

        Map<Long, String> userIdNameMap = getUserIdNameMap();
        Map<Long, List<UserRoleVO>> userRoleMap = getUserRoleMap(dbRecords.stream().map(UserPageDTO::getId).toList());

        return dbRecords
                .stream()
                .map(dbRecord -> {
                    UserPageVO vo = userConverter.toUserPageVO(dbRecord);
                    vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, vo.getStatus()));
                    vo.setTypeDesc(CodeDescEnumUtil.getDescByCode(UserTypeEnum.class, vo.getType()));

                    vo.setCreateUserName(userIdNameMap.get(vo.getCreateUserId()));
                    vo.setUpdateUserName(userIdNameMap.get(vo.getUpdateUserId()));
                    vo.setRoles(userRoleMap.getOrDefault(vo.getId(), List.of()));

                    vo.setAdminUser(Objects.equals(vo.getId(), CommonConstant.ADMIN_USER_ID));
                    return vo;
                })
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public long addUser(UserAddDTO userAddParam) {

        List<Long> roleIds = validateRoleIds(userAddParam.getRoleIds());
        String username = userAddParam.getUsername();
        String name = userAddParam.getName();
        String password = userAddParam.getPassword();
        String confirmPassword = userAddParam.getConfirmPassword();
        String phone = userAddParam.getPhone();
        String email = userAddParam.getEmail();
        log.info("新增用户,username:{},name:{},phone:{},email:{}", username, name, phone, email);

        Assert.isTrue(Objects.equals(password, confirmPassword), "两次密码输入不一致");
        Assert.isTrue(!Objects.equals(name, CommonConstant.SYSTEM_USER_NAME), "姓名不能使用" + CommonConstant.SYSTEM_USER_NAME);

        Long usernameCount = baseMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
        Assert.isTrue(usernameCount <= 0, "用户名已存在");

        if (StringUtils.isNotBlank(phone)) {
            Long phoneCount = baseMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, phone));
            Assert.isTrue(phoneCount <= 0, "手机号已存在");
        }

        if (StringUtils.isNotBlank(email)) {
            Long emailCount = baseMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getEmail, email));
            Assert.isTrue(emailCount <= 0, "邮箱已存在");
        }

        User user = new User();
        long id = IdWorker.getId();
        user.setId(id);
        user.setUsername(username);
        user.setName(name);
        user.setPassword(UserHelper.encryptPassword(password));
        user.setStatus(UserStatusEnum.ENABLED.getCode());
        user.setType(UserTypeEnum.NORMAL.getCode());
        user.setPhone(Optional.ofNullable(phone).orElse(""));
        user.setEmail(Optional.ofNullable(email).orElse(""));
        user.setDeleteFlag(CommonConstant.NOT_DELETE_FLAG);

        baseMapper.insert(user);
        insertUserRoles(id, roleIds);

        // 添加日志
        addLog(id, "新增", "新增用户");

        // 清除缓存
        clearUserCacheAfterCommit();

        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public boolean updateUser(UserUpdateDTO userUpdateParam) {
        log.info("更新用户,参数:{}", JsonMapper.shared().writeValueAsString(userUpdateParam));

        List<Long> roleIds = validateRoleIds(userUpdateParam.getRoleIds());
        Long id = userUpdateParam.getId();
        String username = userUpdateParam.getUsername();
        String name = userUpdateParam.getName();
        String phone = userUpdateParam.getPhone();
        String email = userUpdateParam.getEmail();

        User user = getUserByIdAssertExist(id);

        Long usernameCount = baseMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getUsername, username).ne(User::getId, id));
        Assert.isTrue(usernameCount <= 0, "用户名已存在");

        Assert.isTrue(!Objects.equals(name, CommonConstant.SYSTEM_USER_NAME), "姓名不能使用" + CommonConstant.SYSTEM_USER_NAME);

        if (StringUtils.isNotBlank(phone)) {
            Long phoneCount = baseMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getPhone, phone).ne(User::getId, id));
            Assert.isTrue(phoneCount <= 0, "手机号已存在");
        }

        if (StringUtils.isNotBlank(email)) {
            Long emailCount = baseMapper.selectCount(Wrappers.<User>lambdaQuery().eq(User::getEmail, email).ne(User::getId, id));
            Assert.isTrue(emailCount <= 0, "邮箱已存在");
        }

        List<Long> existRoleIds = userRoleRelevanceMapper
                .selectList(Wrappers.<UserRoleRelevance>lambdaQuery()
                        .eq(UserRoleRelevance::getUserId, id)
                        .select(UserRoleRelevance::getRoleId))
                .stream()
                .map(UserRoleRelevance::getRoleId)
                .distinct()
                .toList();

        // 角色id和名称映射
        Map<Long, String> roleIdNameMap = getRoleIdNameMap(roleIds, existRoleIds);

        UserUpdateDTO originUserInfo = convertOriginUserParam(user, existRoleIds);
        String compareLog = ObjectCompareUtil.compareLog(originUserInfo, userUpdateParam,
                ObjectCompareCustom.<UserUpdateDTO, List<Long>>ofCollection(UserUpdateDTO::getRoleIds,
                        value -> value.stream().collect(Collectors.toMap(String::valueOf, v -> roleIdNameMap.getOrDefault(v, "")))));

        baseMapper.update(Wrappers.<User>lambdaUpdate()
                .set(User::getUsername, username)
                .set(User::getName, name)
                .set(User::getPhone, Optional.ofNullable(phone).orElse(""))
                .set(User::getEmail, Optional.ofNullable(email).orElse(""))
                .eq(User::getId, id));
        updateUserRoles(id, existRoleIds, roleIds);

        // 添加日志
        if (StringUtils.isNotBlank(compareLog)) {
            addLog(id, "编辑", "编辑用户，" + compareLog);
        }

        // 清除缓存
        clearUserCacheAfterCommit();

        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public Boolean updateCurrentUser(UserUpdateCurrentDTO updateParam) {
        log.info("更新当前用户信息,参数:{}", JsonMapper.shared().writeValueAsString(updateParam));

        Long userId = SystemContext.getUserIdAssertExist();
        UserUpdateCurrentTypeEnum updateType = CodeDescEnumUtil.getEnumByCode(UserUpdateCurrentTypeEnum.class, updateParam.getUpdateType());
        AssertUtil.notNull(updateType, "修改类型不正确");

        String value = normalizeCurrentUserValue(updateType, updateParam);

        SFunction<User, String> column = switch (updateType) {
            case NAME -> User::getName;
            case PHONE -> User::getPhone;
            case EMAIL -> User::getEmail;
        };

        getUserByIdAssertExist(userId);

        baseMapper.update(new User(), Wrappers.<User>lambdaUpdate()
                .set(column, value)
                .eq(User::getId, userId));

        if (StringUtils.isNotBlank(value)) {
            addLog(userId, "编辑", "修改" + updateType.getDesc() + ":" + value);
        } else {
            addLog(userId, "编辑", "修改" + updateType.getDesc() + "为空");
        }

        // 清除缓存
        clearUserCacheAfterCommit();

        return true;
    }

    private String normalizeCurrentUserValue(UserUpdateCurrentTypeEnum updateType, UserUpdateCurrentDTO updateParam) {
        return switch (updateType) {
            case NAME -> {
                String name = StringUtils.stripToNull(updateParam.getName());
                AssertUtil.notNull(name, "姓名不能为空");
                AssertUtil.isTrue(name.length() <= 100, "姓名长度不能超过100");
                AssertUtil.isTrue(!Objects.equals(name, CommonConstant.SYSTEM_USER_NAME), "姓名不能使用" + CommonConstant.SYSTEM_USER_NAME);
                yield name;
            }
            case PHONE -> {
                String phone = StringUtils.stripToNull(updateParam.getPhone());
                AssertUtil.isTrue(phone == null || PROFILE_PHONE_PATTERN.matcher(phone).matches(), "手机号格式不正确");
                yield phone;
            }
            case EMAIL -> {
                String email = StringUtils.stripToNull(updateParam.getEmail());
                AssertUtil.isTrue(email == null || email.length() <= 200 && PROFILE_EMAIL_PATTERN.matcher(email).matches(),
                        "邮箱格式不正确");
                yield email;
            }
        };
    }

    private Map<Long, String> getRoleIdNameMap(List<Long> roleIds, List<Long> existRoleIds) {
        List<Long> allRoleIds = Lists.newArrayList();
        if (CollUtil.isNotEmpty(roleIds)) {
            allRoleIds.addAll(roleIds);
        }
        if (CollUtil.isNotEmpty(existRoleIds)) {
            allRoleIds.addAll(existRoleIds);
        }
        if (CollUtil.isEmpty(allRoleIds)) {
            return Collections.emptyMap();
        }

        return roleMapper
                .selectList(Wrappers.<Role>lambdaQuery().in(Role::getId, allRoleIds)
                        .select(Role::getId, Role::getName))
                .stream()
                .collect(Collectors.toMap(Role::getId, Role::getName));
    }

    private UserUpdateDTO convertOriginUserParam(User user, List<Long> existRoleIds) {
        Long userId = user.getId();

        UserUpdateDTO originUserParam = new UserUpdateDTO();
        originUserParam.setId(userId);
        originUserParam.setUsername(user.getUsername());
        originUserParam.setName(user.getName());
        originUserParam.setPhone(user.getPhone());
        originUserParam.setEmail(user.getEmail());
        originUserParam.setRoleIds(existRoleIds);

        return originUserParam;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public boolean deleteUserById(IdDTO idParam) {
        log.info("删除用户,参数:{}", JsonMapper.shared().writeValueAsString(idParam));
        Long id = idParam.getId();

        // 判断数据是否存在
        User user = getUserByIdAssertExist(id);
        AssertUtil.isTrue(UserTypeEnum.NORMAL.getCode().equals(user.getType()), "系统用户不能删除");

        boolean success = baseMapper.update(Wrappers.<User>lambdaUpdate()
                .set(User::getDeleteFlag, id)
                .eq(User::getId, id)) > 0;

//        userRoleRelevanceService.remove(Wrappers.<UserRoleRelevance>lambdaQuery().eq(UserRoleRelevance::getUserId, userId));

        // 添加日志
        addLog(id, "删除", "删除用户");

        // 登出系统
        StpUtil.logout(id);

        // 清除缓存
        clearUserCacheAfterCommit();

        return success;
    }

    @Override
    public User getUserById(Serializable id) {
        if (id == null) {
            return null;
        }
        return baseMapper.selectById(id);
    }

    @Override
    public User getUserByIdAssertExist(Serializable id) {
        User record = getUserById(id);
        AssertUtil.notNull(record, () -> I18nUtil.message("data.not.exist"));
        return record;
    }

    @Override
    public Map<Long, String> getUserIdNameMap(Collection<Long> userIds) {

        Map<Long, String> userIdNameMap = getUserIdNameMap();
        if (CollUtil.isEmpty(userIdNameMap) || CollUtil.isEmpty(userIds)) {
            return userIdNameMap;
        }

        Map<Long, String> result = Maps.newHashMap();

        userIdNameMap.forEach((k, v) -> {
            if (userIds.contains(k)) {
                result.put(k, v);
            }
        });

        return result;
    }

    @Override
    public Map<Long, String> getUserIdNameMap() {

        String key = RedisKey.USER_ID_NAME_MAP;

        Map<Long, String> cache = redisHelper.get(CacheRegion.USER, key, new TypeReference<>() {
        });

        if (Objects.nonNull(cache)) {
            return cache;
        }

        // 用户ID和姓名
        Map<Long, String> userIdNameMap = baseMapper
                .selectList(Wrappers.<User>lambdaQuery()
                        .select(User::getId, User::getName))
                .stream()
                .collect(Collectors.toMap(User::getId, User::getName));

        userIdNameMap.put(CommonConstant.SYSTEM_USER_ID, CommonConstant.SYSTEM_USER_NAME);

        redisHelper.setEx(CacheRegion.USER, key, userIdNameMap, 3, TimeUnit.DAYS);

        return userIdNameMap;
    }

    @Override
    public User getByUsername(String username) {
        if (StringUtils.isBlank(username)) {
            return null;
        }
        return baseMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
    }

    private void addLog(Long businessKey, String operationType, String content) {
        CommonLogAddDTO commonLog = CommonLogAddDTO.builder()
                .businessType(CommonLogBusinessTypeEnum.USER.getCode())
                .businessKey(String.valueOf(businessKey))
                .operationType(operationType)
                .content(content)
                .build();
        commonLogService.addLog(commonLog);
    }

    private void clearUserCacheAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            clearUserCache();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                clearUserCache();
            }
        });
    }

    private void clearUserCache() {
        redisHelper.deleteByCacheRegion(CacheRegion.USER);
        redisHelper.deleteByCacheRegion(CacheRegion.PERMISSION);
    }

    private List<Long> validateRoleIds(List<Long> roleIds) {
        AssertUtil.notEmpty(roleIds, "角色ID集合不能为空");
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(roleIds));
        AssertUtil.isTrue(ids.stream().allMatch(id -> id != null && id > 0), "角色ID必须为正数");
        long count = roleMapper.selectCount(Wrappers.<Role>lambdaQuery().in(Role::getId, ids));
        AssertUtil.isTrue(count == ids.size(), "角色不存在或已删除");
        return ids;
    }

    private void updateUserRoles(Long userId, List<Long> existingRoleIds, List<Long> requestedRoleIds) {
        Set<Long> requestedRoles = new HashSet<>(requestedRoleIds);
        List<Long> rolesToRemove = existingRoleIds.stream()
                .filter(roleId -> !requestedRoles.contains(roleId))
                .toList();
        if (!rolesToRemove.isEmpty()) {
            userRoleRelevanceMapper.delete(Wrappers.<UserRoleRelevance>lambdaQuery()
                    .eq(UserRoleRelevance::getUserId, userId)
                    .in(UserRoleRelevance::getRoleId, rolesToRemove));
        }

        Set<Long> existingRoles = new HashSet<>(existingRoleIds);
        List<Long> rolesToAdd = requestedRoleIds.stream()
                .filter(roleId -> !existingRoles.contains(roleId))
                .toList();
        if (!rolesToAdd.isEmpty()) {
            insertUserRoles(userId, rolesToAdd);
        }
    }

    private void insertUserRoles(Long userId, List<Long> roleIds) {
        List<UserRoleRelevance> links = new ArrayList<>(roleIds.size());
        for (Long roleId : roleIds) {
            UserRoleRelevance link = new UserRoleRelevance();
            link.setId(IdWorker.getId());
            link.setUserId(userId);
            link.setRoleId(roleId);
            links.add(link);
        }
        for (List<UserRoleRelevance> batch : CollUtil.split(links, SuperMapper.DEFAULT_BATCH_SIZE)) {
            AssertUtil.isTrue(userRoleRelevanceMapper.insertBatchSomeColumn(batch) == batch.size(), "保存用户角色失败");
        }
    }

    private Map<Long, List<UserRoleVO>> getUserRoleMap(Collection<Long> userIds) {
        if (CollUtil.isEmpty(userIds)) {
            return Map.of();
        }
        List<UserRoleRelevance> links = userRoleRelevanceMapper.selectList(Wrappers.<UserRoleRelevance>lambdaQuery()
                .in(UserRoleRelevance::getUserId, new LinkedHashSet<>(userIds))
                .select(UserRoleRelevance::getUserId, UserRoleRelevance::getRoleId)
                .orderByAsc(UserRoleRelevance::getRoleId));
        if (links.isEmpty()) {
            return Map.of();
        }
        List<Long> roleIds = links.stream().map(UserRoleRelevance::getRoleId).distinct().toList();
        Map<Long, UserRoleVO> roles = new HashMap<>();
        for (Role role : roleMapper.selectList(Wrappers.<Role>lambdaQuery()
                .in(Role::getId, roleIds)
                .select(Role::getId, Role::getCode, Role::getName))) {
            roles.put(role.getId(), userConverter.toUserRoleVO(role));
        }
        Map<Long, LinkedHashSet<Long>> groupedRoleIds = new HashMap<>();
        for (UserRoleRelevance link : links) {
            groupedRoleIds.computeIfAbsent(link.getUserId(), ignored -> new LinkedHashSet<>()).add(link.getRoleId());
        }
        Map<Long, List<UserRoleVO>> result = new HashMap<>();
        groupedRoleIds.forEach((userId, ids) -> result.put(userId,
                ids.stream().map(roles::get).filter(Objects::nonNull).toList()));
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public boolean updateStatus(UserUpdateStatusDTO updateStatusDTO) {
        log.info("更新状态,参数:{}", JsonMapper.shared().writeValueAsString(updateStatusDTO));

        Long userId = updateStatusDTO.getId();
        String status = updateStatusDTO.getStatus();

        User user = getUserByIdAssertExist(userId);
        AssertUtil.isTrue(UserTypeEnum.NORMAL.getCode().equals(user.getType()), "该用户不能修改状态");

        boolean success = true;

        if (!Objects.equals(status, user.getStatus())) {
            success = baseMapper.update(Wrappers.<User>lambdaUpdate()
                    .set(User::getStatus, status)
                    .eq(User::getId, userId)) > 0;

            // 添加日志
            addLog(userId, "编辑", CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, status) + "用户");
        }

        if (!UserStatusEnum.ENABLED.getCode().equals(status)) {
            // 登出系统
            StpUtil.logout(userId);
        }

        // 清除缓存
        clearUserCacheAfterCommit();

        return success;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public boolean updatePassword(UserUpdatePasswordDTO userUpdatePasswordDTO) {
        Long userId = SystemContext.getUserIdAssertExist();
        log.info("修改密码,用户ID:{}", userId);

        String oldPassword = userUpdatePasswordDTO.getOldPassword();
        String password = userUpdatePasswordDTO.getPassword();
        String confirmPassword = userUpdatePasswordDTO.getConfirmPassword();

        AssertUtil.isTrue(Objects.equals(password, confirmPassword), "两次密码输入不一致");

        User user = getUserByIdAssertExist(userId);
        AssertUtil.isTrue(UserHelper.checkPassword(oldPassword, user.getPassword()), "旧密码不正确");

        baseMapper.update(Wrappers.<User>lambdaUpdate()
                .set(User::getPassword, UserHelper.encryptPassword(password))
                .eq(User::getId, userId));

        // 添加日志
        addLog(userId, "修改密码", "修改密码成功");

        // 登出系统
        StpUtil.logout(userId);

        // 清除缓存
        clearUserCacheAfterCommit();

        return true;
    }

    @Transactional(rollbackFor = Exception.class)
    @Override
    public boolean resetPassword(UserResetPasswordDTO userResetPasswordDTO) {
        Long userId = userResetPasswordDTO.getId();
        log.info("重置密码,用户ID:{}", userId);

        String password = userResetPasswordDTO.getPassword();
        String confirmPassword = userResetPasswordDTO.getConfirmPassword();

        AssertUtil.isTrue(Objects.equals(password, confirmPassword), "两次密码输入不一致");

        baseMapper.update(Wrappers.<User>lambdaUpdate()
                .set(User::getPassword, UserHelper.encryptPassword(password))
                .eq(User::getId, userId));

        // 添加日志
        addLog(userId, "重置密码", "重置密码成功");

        // 登出系统
        StpUtil.logout(userId);

        // 清除缓存
        clearUserCacheAfterCommit();

        return true;
    }

    @Override
    public UserDetailVO detail(IdDTO idDTO) {
        User user = getUserById(idDTO.getId());
        if (Objects.isNull(user)) {
            return null;
        }

        UserDetailVO vo = userConverter.toUserDetailVO(user);
        vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, vo.getStatus()));
        vo.setTypeDesc(CodeDescEnumUtil.getDescByCode(UserTypeEnum.class, vo.getType()));

        Map<Long, String> userIdNameMap = getUserIdNameMap();

        vo.setCreateUserName(userIdNameMap.get(vo.getCreateUserId()));
        vo.setUpdateUserName(userIdNameMap.get(vo.getUpdateUserId()));
        vo.setRoles(getUserRoleMap(List.of(vo.getId())).getOrDefault(vo.getId(), List.of()));

        vo.setAdminUser(Objects.equals(vo.getId(), CommonConstant.ADMIN_USER_ID));
        return vo;
    }

    @Override
    public UserInfoVO currentUserInfo() {
        UserPermissionDTO userPermission = permissionService.getCurrentUserPermission();

        UserInfoVO vo = userConverter.toUserInfoVO(userPermission);
        vo.setStatusDesc(CodeDescEnumUtil.getDescByCode(UserStatusEnum.class, vo.getStatus()));
        vo.setTypeDesc(CodeDescEnumUtil.getDescByCode(UserTypeEnum.class, vo.getType()));

        vo.setAuthMenuList(menuService.userPermissionMenuTree(userPermission));

        return vo;
    }

    @Override
    public List<SelectCombobox> userCombobox(String status) {

        // 用户ID和姓名
        return baseMapper
                .selectList(Wrappers.<User>lambdaQuery()
                        .eq(StringUtils.isNotBlank(status), User::getStatus, status)
                        .select(User::getId, User::getName))
                .stream()
                .map(v -> new SelectCombobox(String.valueOf(v.getId()), v.getName()))
                .sorted(Comparator.comparing(SelectCombobox::getLabel))
                .toList();
    }
}
