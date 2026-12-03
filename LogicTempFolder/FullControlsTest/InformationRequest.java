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
		return "logs";
	}
	
	private String userPull()
	{
		return "users";
	}
	
	private String lockPull()
	{
		return "locks";
	}
}