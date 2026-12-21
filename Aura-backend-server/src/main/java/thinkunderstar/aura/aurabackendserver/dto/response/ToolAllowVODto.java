package thinkunderstar.aura.aurabackendserver.dto.response;

import lombok.Data;

@Data
public class ToolAllowVODto {
    private long userId;
    private long agentId;
    private String choice;
    private String edition;
    private int enableWebSearch;

    /**
     * 1-账户有积分，允许继续；0-积分为0，走无积分死回复分路
     */
    private int hasPoints;
}
