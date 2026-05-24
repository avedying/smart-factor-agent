package com.example.smartfactory.observability;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Aspect
@Component
public class ExecutionTraceAspect {

    private static final Logger log = LoggerFactory.getLogger(ExecutionTraceAspect.class);

    // 拦截节点执行：打印节点名称、耗时以及节点向状态中写入了什么更新数据
    @Around("execution(* com.example.smartfactory.agents.AgentNodes.*(..)) || " +
            "execution(* com.example.smartfactory.tools.ToolNode.*(..))")
    public Object traceNode(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.nanoTime();
        try {
            Object result = pjp.proceed(); // 让目标方法执行，并拿到返回值（通常是 Map）
            long tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            log.info("\n====== 节点执行完毕 ======\n节点名称: {}\n耗时: {} ms\n输出的更新数据 (Map): {}\n==========================",
                    pjp.getSignature().toShortString(), tookMs, result);
            return result;
        } catch (Exception e) {
            log.error("节点执行异常: {}", pjp.getSignature().toShortString(), e);
            throw e;
        }
    }

    // 拦截 LLM 调用：打印给大模型的 Prompt 以及大模型真实的文本回答
    @Around("execution(* com.example.smartfactory.llm.LlmClient.generateText(..))")
    public Object traceLlm(ProceedingJoinPoint pjp) throws Throwable {
        Object[] args = pjp.getArgs();
        String prompt = (args != null && args.length > 0 && args[0] instanceof String s) ? s : "";
        long start = System.nanoTime();
        try {
            Object result = pjp.proceed(); // 拿到大模型返回的字符串
            long tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            log.info("\n====== LLM 调用详情 ======\n耗时: {} ms\n【发送给大模型的 Prompt】:\n{}\n\n【大模型回复的文本】:\n{}\n==========================",
                    tookMs, prompt, result);
            return result;
        } catch (Exception e) {
            log.error("大模型调用异常", e);
            throw e;
        }
    }
}