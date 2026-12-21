package thinkunderstar.aura.aurabackendserver.service.core.impl;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import thinkunderstar.aura.aurabackendserver.common.Result;
import thinkunderstar.aura.aurabackendserver.dto.request.ChatDto;
import thinkunderstar.aura.aurabackendserver.dto.request.ToolAllowDto;
import thinkunderstar.aura.aurabackendserver.dto.response.*;
import thinkunderstar.aura.aurabackendserver.entity.Agent;
import thinkunderstar.aura.aurabackendserver.entity.Message;
import thinkunderstar.aura.aurabackendserver.entity.User;
import thinkunderstar.aura.aurabackendserver.exception.BusinessException;
import thinkunderstar.aura.aurabackendserver.mapper.AgentKbBindingMapper;
import thinkunderstar.aura.aurabackendserver.mapper.KnowledgeBaseMapper;
import thinkunderstar.aura.aurabackendserver.mapper.MessageMapper;
import thinkunderstar.aura.aurabackendserver.service.core.BillingService;
import thinkunderstar.aura.aurabackendserver.service.core.SysChatService;
import thinkunderstar.aura.aurabackendserver.service.wrapper.AgentService;
import thinkunderstar.aura.aurabackendserver.service.wrapper.MessageService;
import thinkunderstar.aura.aurabackendserver.service.wrapper.UserService;
import thinkunderstar.aura.aurabackendserver.util.RedisTokenBucketLimiter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
public class SysChatServiceImpl implements SysChatService {
    private static final String USAGE_PREFIX = "[USAGE]";

    private final RedisTokenBucketLimiter redisTokenBucketLimiter;
    private final AgentService agentService;
    private final MessageMapper messageMapper;
    private final MessageService messageService;
    private final WebClient webClient;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final AgentKbBindingMapper agentKbBindingMapper;
    private final SensitiveWordManager sensitiveWordManager;
    private final BillingService billingService;
    private final ObjectMapper objectMapper;
    private final UserService userService;

    public SysChatServiceImpl(RedisTokenBucketLimiter redisTokenBucketLimiter, AgentService agentService, MessageMapper messageMapper, MessageService messageService, WebClient webClient, KnowledgeBaseMapper knowledgeBaseMapper, AgentKbBindingMapper agentKbBindingMapper, SensitiveWordManager sensitiveWordManager, BillingService billingService, ObjectMapper objectMapper, UserService userService) {
        this.redisTokenBucketLimiter = redisTokenBucketLimiter;
        this.agentService = agentService;
        this.messageMapper = messageMapper;
        this.messageService = messageService;
        this.webClient = webClient;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.agentKbBindingMapper = agentKbBindingMapper;
        this.sensitiveWordManager = sensitiveWordManager;
        this.billingService = billingService;
        this.objectMapper = objectMapper;
        this.userService = userService;
    }

    /** 用户是否还有积分：points > 0 才允许真正调用 LLM，否则走 Python 端无积分死回复分路 */
    private int hasPoints(Long userId) {
        User user = userService.getById(userId);
        return user != null && user.getPoints() != null && user.getPoints() > 0 ? 1 : 0;
    }

    /**
     * 剥掉 Python SSE 帧可能携带的 data: 前缀。
     * Java 用 bodyToFlux(String.class) 收到的是 python yield 的原始文本，
     * 若转发链路多包了一层 data:，这里统一归一化，避免 [USAGE]/[INTERRUPT] 判断失效。
     */
    private static String normalizeFrame(String raw) {
        String value = raw.trim();
        if (value.startsWith("data:")) {
            value = value.substring("data:".length()).trim();
        }
        return value;
    }

    /**
     * 处理 Python 流末尾的 [USAGE] 事件：扣费并把用量以 event:usage 转发给前端。
     * 扣费按 requestId 幂等，重复事件只扣一次。
     */
    private void handleUsage(String data, SseEmitter emitter, String requestId,
                             Long userId, Long agentId) {
        try {
            String json = data.substring(USAGE_PREFIX.length());
            JsonNode node = objectMapper.readTree(json);
            long inputTokens = node.path("input_tokens").asLong(0);
            long outputTokens = node.path("output_tokens").asLong(0);
            int webSearch = node.path("web_search").asInt(0);
            boolean hasAnswer = node.path("has_answer").asInt(0) == 1;

            UsageVO vo = billingService.charge(requestId, userId, agentId,
                    inputTokens, outputTokens, webSearch);

            // 本轮产生了 AI 文本回复时，把消耗回填到该 agent 最新一条 assistant 消息，供历史展示
            if (hasAnswer) {
                Message latestAssistant = messageService.getOne(
                        new LambdaQueryWrapper<Message>()
                                .eq(Message::getAgentId, agentId)
                                .eq(Message::getRole, "assistant")
                                .orderByDesc(Message::getCreateTime)
                                .orderByDesc(Message::getId)
                                .last("limit 1")
                );
                if (latestAssistant != null) {
                    latestAssistant.setPointsCost(vo.getPointsCost());
                    messageService.updateById(latestAssistant);
                }
            }

            emitter.send(SseEmitter.event()
                    .name("usage")
                    .data(objectMapper.writeValueAsString(vo)));
        } catch (Exception e) {
            log.warn("[billing] 处理 usage 事件失败: requestId={}, err={}", requestId, e.getMessage());
        }
    }

    @Override
    public Result<Page<MessageVODto>> getChatMessages(int page, int size, Long agentId) {
        if (agentId == null){
            throw new BusinessException("获取agent对话接口的参数接收异常");
        }

        if (page < 1){
            page = 1;
        }

        if (size < 1){
            size = 20;
        }

        if (size > 100){
            size = 100;
        }

        long loginId = StpUtil.getLoginIdAsLong();
        if (!redisTokenBucketLimiter.tryAcquireByUser(String.valueOf(loginId), 20, 1)){
            throw new BusinessException("获取agent历史对话过于频繁，请稍后再试");
        }

        Agent agent = agentService.getById(agentId);
        if (agent == null || agent.getUserId() != loginId){
            throw new BusinessException("您无权获取该agent的历史对话记录");
        }

        Page<MessageVODto> pageVO = new Page<>(page, size);
        Page<MessageVODto> messageVODtoPage = messageMapper.selectMessageVODto(pageVO, agentId);

        return Result.success(messageVODtoPage);
    }

    @Override
    public SseEmitter chatWithAgent(Long agentId, ChatDto chatDto) {
        if (agentId == null ||  chatDto == null){
            throw new BusinessException("AI对话接口的参数接收异常");
        }

        if (chatDto.getHumanContent().trim().isEmpty()){
            throw new BusinessException("发送给AI的消息不能为空");
        }

        //用户级限流
        long loginId = StpUtil.getLoginIdAsLong();
        if (!redisTokenBucketLimiter.tryAcquireByUser(String.valueOf(loginId), 20, 1)){
            throw new BusinessException("与AI对话过去频繁，请稍后再试");
        }

        //鉴权
        Agent agent = agentService.getById(agentId);
        if (agent == null || agent.getUserId() != loginId){
            throw new BusinessException("您无权与该ai对话");
        }

        //判断会话状态
        Message message = messageService.getOne(
                new LambdaQueryWrapper<Message>()
                        .eq(Message::getAgentId, agentId)
                        .orderByDesc(Message::getCreateTime)
                        .orderByDesc(Message::getId)
                        .last("limit 1")
        );

        if (message != null){
            if (message.getRole().equals("tool_confirm")){
                throw new BusinessException("工具调用未确认，请确认后在发送信息");
            } else if (message.getRole().equals("user")) {
                throw new BusinessException("请在ai消息发完后，在发送新的对话");
            }
        }

        //构建请求体
        ChatVODto chatVODto = new ChatVODto();
        chatVODto.setUserId(loginId);
        chatVODto.setHumanContent(chatDto.getHumanContent());
        chatVODto.setEnableWebSearch(chatDto.getEnableWebSearch());
        if (sensitiveWordManager.checkSensitiveWord(chatVODto.getHumanContent())){
            chatVODto.setIsSensitive(1);
        }else {
            chatVODto.setIsSensitive(0);
        }
        //账户积分检查：无积分让 Python 走死回复分路，不调用 LLM
        chatVODto.setHasPoints(hasPoints(loginId));

        //获取绑定的知识库信息
        List<Long> kbIds = agentKbBindingMapper.selectKbIdsByAgentId(agentId);
        List<KnowledgeBaseVODto> knowledgeBases = new ArrayList<>();

        if (kbIds != null && !kbIds.isEmpty()) {
            knowledgeBases = knowledgeBaseMapper.selectByIds(kbIds)
                    .stream()
                    .map(knowledgeBase -> new KnowledgeBaseVODto(
                            knowledgeBase.getCollectionName(),
                            knowledgeBase.getDescription()
                    ))
                    .collect(Collectors.toList());
        }

        chatVODto.setKnowledgeBases(knowledgeBases);

        //向python端发送请求，并分装sse协议返回给前端
        SseEmitter sseEmitter = new SseEmitter(120_000L);
        final String requestId = UUID.randomUUID().toString();
        webClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/api/v1/chat/send/{agentId}")
                        .build(agentId)
                )
                .bodyValue(chatVODto)
                .retrieve()
                .bodyToFlux(String.class)
                .filter(s -> s != null && !s.trim().isEmpty())
                .subscribe(
                        data -> {
                            try {
                                String value = normalizeFrame(data);
                                if (value.startsWith(USAGE_PREFIX)){
                                    // 流末尾的 token 用量：扣费并转发给前端
                                    log.info("[billing] 收到usage帧: {}", value);
                                    handleUsage(value, sseEmitter, requestId, loginId, agentId);
                                } else if (value.startsWith("[INTERRUPT]")){
                                    String interrupt_value_json = value.substring("[INTERRUPT]".length());
                                    Message tool_message = new Message();
                                    tool_message.setAgentId(agentId);
                                    tool_message.setRole("tool_confirm");
                                    tool_message.setContent(interrupt_value_json);
                                    messageService.save(tool_message);

                                    sseEmitter.send(
                                            SseEmitter.event().name("interrupt").data(interrupt_value_json)
                                    );
                                } else {
                                    sseEmitter.send(value);
                                }
                            }catch (Exception e){
                                sseEmitter.completeWithError(e);
                            }
                        },
                        sseEmitter::completeWithError,
                        sseEmitter::complete
                );

        return sseEmitter;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SseEmitter toolAllow(Long agentId, ToolAllowDto toolAllowDto) {
        if (agentId == null || toolAllowDto == null){
            throw new BusinessException("工具调用确认接口的参数接收异常");
        }

        if (
                toolAllowDto.getChoice() ==  null
                        || !List.of("approve","reject","edit").contains(toolAllowDto.getChoice())
        ) {
            throw new BusinessException("工具调用接口，用户传入的choice值异常");
        }

        if (toolAllowDto.getChoice().equals("edit")
                && (toolAllowDto.getEdition() == null ||  toolAllowDto.getEdition().trim().isEmpty())){
            throw new BusinessException("edition内容不能为空");
        }

        //限流
        long loginId = StpUtil.getLoginIdAsLong();
        if (!redisTokenBucketLimiter.tryAcquireByUser(String.valueOf(loginId), 20, 1)){
            throw new BusinessException("工具调用过于频繁，请稍后再试");
        }

        //鉴权
        Agent agent = agentService.getById(agentId);
        if (agent == null || agent.getUserId() != loginId){
            throw new BusinessException("您无权对该agent操作");
        }

        //异常调用过滤
        Message message = messageService.getOne(
                new LambdaQueryWrapper<Message>()
                        .eq(Message::getAgentId, agentId)
                        .orderByDesc(Message::getCreateTime)
                        .orderByDesc(Message::getId)
                        .last("limit 1")
        );

        if (message == null || !message.getRole().equals("tool_confirm")){
            throw new BusinessException("只有工具调用确认才能调用该接口");
        }

        message.setAction(toolAllowDto.getChoice());
        message.setEditedContent(toolAllowDto.getEdition());
        messageService.updateById(message);

        //封装body
        ToolAllowVODto toolAllowVODto = new ToolAllowVODto();
        toolAllowVODto.setUserId(loginId);
        toolAllowVODto.setAgentId(agentId);
        toolAllowVODto.setChoice(toolAllowDto.getChoice());
        toolAllowVODto.setEdition(toolAllowDto.getEdition());
        toolAllowVODto.setEnableWebSearch(toolAllowDto.getEnableWebSearch());
        //账户积分检查：无积分让 Python 走死回复分路，不调用 LLM
        toolAllowVODto.setHasPoints(hasPoints(loginId));

        //封装sse协议
        SseEmitter sseEmitter = new SseEmitter(120_000L);
        final String requestId = UUID.randomUUID().toString();
        webClient.post()
                .uri("/api/v1/chat/tool_allow")
                .bodyValue(toolAllowVODto)
                .retrieve()
                .bodyToFlux(String.class)
                .filter(s -> s != null && !s.trim().isEmpty())
                .subscribe(
                        data -> {
                            try {
                                String value = normalizeFrame(data);
                                if (value.startsWith(USAGE_PREFIX)){
                                    log.info("[billing] 收到usage帧(toolAllow): {}", value);
                                    handleUsage(value, sseEmitter, requestId, loginId, agentId);
                                } else if (value.startsWith("[INTERRUPT]")){
                                    String interrupt_value_json = value.substring("[INTERRUPT]".length());
                                    Message tool_message = new Message();
                                    tool_message.setAgentId(agentId);
                                    tool_message.setRole("tool_confirm");
                                    tool_message.setContent(interrupt_value_json);
                                    messageService.save(tool_message);

                                    sseEmitter.send(
                                            SseEmitter.event().name("interrupt").data(interrupt_value_json)
                                    );
                                } else {
                                    sseEmitter.send(value);
                                }
                            }catch (Exception e){
                                sseEmitter.completeWithError(e);
                            }
                        },
                        sseEmitter::completeWithError,
                        sseEmitter::complete
                );

        return sseEmitter;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> clearSessionMessage(Long agentId) {
        //接口参数检查
        if (agentId == null){
            throw new BusinessException("清空agent会话记录接口的参数接收异常");
        }

        //限流
        long loginId = StpUtil.getLoginIdAsLong();
        if (!redisTokenBucketLimiter.tryAcquireByUser(String.valueOf(loginId), 5, 0.1)){
            throw new BusinessException("清空agent的会话记录过于平凡，请稍后再试");
        }

        //鉴权
        Agent agent = agentService.getById(agentId);
        if (agent == null || agent.getUserId() != loginId){
            throw new BusinessException("您无权清空该agent的会话记录");
        }

        //清空MySQL中存的会话记录
        messageMapper.delete(new LambdaQueryWrapper<Message>().eq(Message::getAgentId, agentId));

        //调用python端服务的接口，删除该agent的会话状态，和完整记忆库
        Result result = webClient.delete()
                .uri(uriBuilder -> uriBuilder.path("/api/v1/chat/clear/{agent_id}").build(agentId))
                .retrieve()
                .bodyToMono(Result.class)
                .block();

        if (result == null || result.getCode() != 200){
            throw new BusinessException("会话记录删除异常");
        }

        return Result.success();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public SseEmitter updateMessage(Long messageId, ChatDto chatDto) {
        //参数接收检测
        if (chatDto == null || messageId == null){
            throw new BusinessException("回溯对话接口的参数接收异常");
        }

        if (chatDto.getHumanContent() == null ||  chatDto.getHumanContent().trim().isEmpty()){
            throw new BusinessException("修改后的对话不能为空");
        }

        //限流
        long loginId = StpUtil.getLoginIdAsLong();
        if (!redisTokenBucketLimiter.tryAcquireByUser(String.valueOf(loginId), 5, 0.1)){
            throw new BusinessException("回溯对话过于频繁，请稍后再试");
        }

        //鉴权
        Message message = messageService.getById(messageId);
        if (message == null){
            throw new BusinessException("您无权回溯该agent的对话");
        }
        Agent agent = agentService.getById(message.getAgentId());
        if (agent == null || agent.getUserId() != loginId){
            throw new BusinessException("您无权回溯该agent的对话");
        }

        if (!message.getRole().equals("user")) {
            throw new BusinessException("只能修改用户的对话");
        }

        String fromCheckpointId = message.getFromCheckpointId();
        //删除MySQL中回溯语句之后的message
        messageMapper.delete(
                new LambdaQueryWrapper<Message>()
                        .eq(Message::getAgentId,agent.getId())
                        .ge(Message::getCreateTime,message.getCreateTime())
        );

        //封装请求体
        MessageUpdateVODto messageUpdateVODto = new MessageUpdateVODto();
        messageUpdateVODto.setHumanContent(chatDto.getHumanContent());
        messageUpdateVODto.setUserId(loginId);
        messageUpdateVODto.setEnableWebSearch(chatDto.getEnableWebSearch());
        messageUpdateVODto.setMessage(message);
        if (sensitiveWordManager.checkSensitiveWord(chatDto.getHumanContent())){
            messageUpdateVODto.setIsSensitive(1);
        }else {
            messageUpdateVODto.setIsSensitive(0);
        }
        //账户积分检查：无积分让 Python 走死回复分路，不调用 LLM
        messageUpdateVODto.setHasPoints(hasPoints(loginId));

        //获取绑定的知识库信息
        List<Long> kbIds = agentKbBindingMapper.selectKbIdsByAgentId(agent.getId());
        List<KnowledgeBaseVODto> knowledgeBases = new ArrayList<>();

        if (kbIds != null && !kbIds.isEmpty()) {
            knowledgeBases = knowledgeBaseMapper.selectByIds(kbIds)
                    .stream()
                    .map(knowledgeBase -> new KnowledgeBaseVODto(
                            knowledgeBase.getCollectionName(),
                            knowledgeBase.getDescription()
                    ))
                    .collect(Collectors.toList());
        }

        messageUpdateVODto.setKnowledgeBases(knowledgeBases);

        //封装sse协议，并发送请求给python端
        SseEmitter sseEmitter = new SseEmitter(120_000L);
        final String requestId = UUID.randomUUID().toString();
        webClient.put()
                .uri("/api/v1/chat/update")
                .bodyValue(messageUpdateVODto)
                .retrieve()
                .bodyToFlux(String.class)
                .filter(s -> s != null && !s.trim().isEmpty())
                .subscribe(
                        data -> {
                            try {
                                String value = normalizeFrame(data);
                                if (value.startsWith(USAGE_PREFIX)){
                                    log.info("[billing] 收到usage帧(update): {}", value);
                                    handleUsage(value, sseEmitter, requestId, loginId, agent.getId());
                                } else if (value.startsWith("[INTERRUPT]")){
                                    String interrupt_value_json = value.substring("[INTERRUPT]".length());
                                    Message tool_message = new Message();
                                    tool_message.setAgentId(agent.getId());
                                    tool_message.setRole("tool_confirm");
                                    tool_message.setContent(interrupt_value_json);
                                    messageService.save(tool_message);

                                    sseEmitter.send(
                                            SseEmitter.event().name("interrupt").data(interrupt_value_json)
                                    );
                                } else {
                                    sseEmitter.send(value);
                                }
                            }catch (Exception e){
                                sseEmitter.completeWithError(e);
                            }
                        },
                        sseEmitter::completeWithError,
                        sseEmitter::complete
                );

        return sseEmitter;
    }
}
