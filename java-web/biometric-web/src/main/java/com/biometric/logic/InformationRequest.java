package com.biometric.logic;

import java.util.List;
import java.util.Map;

public class InformationRequest extends Request
{
	private String requestResponse;
	private InfoType infoRequested;
	
	public InformationRequest(String username, String password, InfoType requested)
	{
		super(username, password);
		infoRequested = requested;
		
		if (!super.validate())
		{
			infoRequested=InfoType.INVALID_ADMIN_CERT;
		}
	}
	
	public String Execute()
	{
		switch(infoRequested)
		{
			case LOG:
				requestResponse = logPull();
				break;
			case USERS:
				requestResponse = userPull();
				break;
			case LOCKS_STATUS:
				requestResponse = lockPull();
				break;
			case INVALID_ADMIN_CERT:
				requestResponse = "Invalid Admin Credentials!";
				break;
			default:
				requestResponse = "Invalid Request Type!";
				break;
		}
		return requestResponse;
	}
	
	private String logPull()
	{
		List<Map<String, Object>> logs = GlobalFlags.accessLogs.getRecentLogs();
		if(logs.isEmpty())
		{
			return "No logs found!";
		}
		String list = "";
		for(int i=0; i<logs.size(); i++)
		{
			Map<String, Object> log = logs.get(i);
			if(i > 0)
			{
				list += "\n";
			}
			list += log.get("attempted_at")+" | "+log.get("employee_name")+" | "+log.get("employee_id")+" | "+log.get("access_result")+" | "+log.get("reason");
		}
		return list;
	}

	private String userPull()
	{
		String[] users = GlobalFlags.users.getUsers();
		if(users.length == 0)
		{
			return "No users found!";
		}
		return String.join("\n", users);
	}

	private String lockPull()
	{
		return GlobalFlags.lockStates.getLockStates();
	}
}