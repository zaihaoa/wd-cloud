package com.wd.gateway.filter;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.reactor.filter.SaReactorFilter;
import cn.dev33.satoken.router.SaRouter;
import cn.dev33.satoken.stp.StpUtil;
import com.wd.common.core.constants.CommonConstant;
import com.wd.common.core.context.CommonParam;
import com.wd.common.core.context.SystemContext;
import com.wd.common.core.enums.ResponseCodeEnum;
import com.wd.common.core.model.R;
import com.wd.gateway.properties.RouteProperties;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.json.JsonMapper;

/**
 *
 *
 * @author huangwenda
 * @date 2024/4/29 20:33
 **/
@Slf4j
@Configuration
public class SaTokenFilter {

    // 注册 Sa-Token全局过滤器
    @Bean
    public SaReactorFilter getSaReactorFilter(RouteProperties routeProperties) {
        return new SaReactorFilter()
                // 拦截地址
                .addInclude("/**")

                // 前置函数：在每次认证函数之前执行（BeforeAuth 不受 includeList 与 excludeList 的限制，所有请求都会进入）
                .setBeforeAuth(obj -> {

                    if (StpUtil.isLogin()) {
                        // 通用参数
                        CommonParam commonParam = new CommonParam();
                        // 系统上下文
                        SystemContext.set(commonParam);

                        // 用户id
                        long userId = StpUtil.getLoginIdAsLong();
                        commonParam.setUserId(userId);
                        MDC.put(CommonConstant.USER_ID, String.valueOf(userId));

                    }
                })

                // 鉴权方法：每次访问进入
                .setAuth(obj -> {

                    // 校验是否登录
                    SaRouter.match("/**")
                            .notMatch(routeProperties.getActualExcludeList())
                            .check(r -> StpUtil.checkLogin());
                })

                // 异常处理方法：每次setAuth函数出现异常时进入
                .setError(e -> {
                    // 未登录
                    if (e instanceof NotLoginException) {
                        SaHolder.getResponse().setStatus(HttpStatus.UNAUTHORIZED.value());
                        return JsonMapper.shared().writeValueAsString(R.failure(ResponseCodeEnum.NOT_LOGIN.getCode(), ResponseCodeEnum.NOT_LOGIN.getPrompt()));
                    }

                    // 没权限
                    if (e instanceof NotPermissionException) {
                        SaHolder.getResponse().setStatus(HttpStatus.FORBIDDEN.value());
                        return JsonMapper.shared().writeValueAsString(R.failure(ResponseCodeEnum.NOT_PERMISSION.getCode(), ResponseCodeEnum.NOT_PERMISSION.getPrompt()));
                    }
                    return JsonMapper.shared().writeValueAsString(R.failure(e.getMessage()));
                });
    }
}
