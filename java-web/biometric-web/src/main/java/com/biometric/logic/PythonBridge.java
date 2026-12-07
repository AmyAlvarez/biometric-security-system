package com.biometric.logic;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

// This class makes it so that a running Python code can bridge commands into the java logic environment
public class PythonBridge implements Runnable
{
	// Stores the server port we will connect to the Python script over
	public static final int PORT = 5050;

	// Stores the max number of bind attempts
	private static final int BIND_ATTEMPTS = 10;   

	// Actively runs the bridge into the system
	public void run()
	{
		// Declares the server obect we will store this threar on
		ServerSocket server = null;

		// Attempts to bind the sbridge erver to the server port until it is succesful or we fail BIND_ATTEMPTS times
		for(int attempt=0; attempt<BIND_ATTEMPTS && server==null; attempt++)
		{
			// Tries to bind the sbridge erver to the server port
			try
			{
				server = new ServerSocket(PORT, 10, InetAddress.getLoopbackAddress());
			}
			catch (IOException e)
			{
				// Unable to generate the server
				try
				{
					// Sleep the system to allow for further setup time
					Thread.sleep(500);
				}
				catch (InterruptedException ie)
				{
					// Something interupted our threads sleep cycle
					return;
				}
			}
		}

		// Checks if we were unable to start up the bridge server
		if(server == null)
		{
			// Server start up failed (this is often due to the PORT already being in use on the system)
			System.out.println("Python bridge failed to start: port "+PORT+" is in use");
			return;
		}

		// Check if the server is still connected on the Python side
		try (ServerSocket s = server)
		{
			// Python bridge server is connected
			System.out.println("Python bridge listening on port "+PORT);
			// Constantly recieves commands from the Python system and executes them
			while(true)
			{
				Socket python = s.accept();
				new Thread(() -> serve(python)).start();
			}
		}
		catch (Exception e)
		{
			// Python bridge server connection failed
			System.out.println("Python bridge stopped: "+e);
		}
	}

	// Attempts to read in the commands from the Python buffer and show the results of their execution
	private void serve(Socket python)
	{
		// Attempts to retrieve the buffer from the Python script
		try (python;
			BufferedReader in = new BufferedReader(new InputStreamReader(python.getInputStream()));
			PrintWriter out = new PrintWriter(python.getOutputStream(), true))
		{
			// Successful
			System.out.println("Python connected");
			String line;
			while((line = in.readLine()) != null)
			{
				// Converts the python bridge commands into a list of different commands
				String[] cmd = line.trim().split(" ");

				// Runs each of the Python commands called across the bridge and displays thier results
				out.println(handle(cmd));

				// Check if the Python script is requesting a system shutdown
				if(cmd[0].equals("SHUTDOWN"))
				{
					// Shut down requested, end the bridge server connection
					System.out.println("Shutdown requested, exiting");
					System.exit(0);
				}
			}
		}
		catch (Exception e)
		{
			// My bridge failed to account for an error
			System.out.println("Python bridge error: "+e);
		}

		// Something interupted the python bridge
		System.out.println("Python disconnected");
	}

	// This takes the commands recieced in the buffer and equates them to local Java commands
	private String handle(String[] cmd)
	{
		// Tries to equate each of the commands from my pre-approved list over to the connected Python request
		try
		{
			// Identifies selected command
			switch(cmd[0])
			{
				case "NEW":
					// Generates a new camera object
					CameraLogic newCamera = new CameraLogic();
					return ""+GlobalFlags.interfaces.indexOf(newCamera);

				case "KEY":
					// Creates the camera associated key
					return camera(cmd[1]).generateKey();

				case "ACCESS":   // ACCESS <camera> <key> <userId> <level>
					// Updates system access level for the given <userId> & <level> detected by <camera> 
					return camera(cmd[1]).access(cmd[2], Integer.parseInt(cmd[3]), Integer.parseInt(cmd[4]));

				case "UPDATE":   // UPDATE <camera> <level> <key>  (deprecated)
					// Updates system access level for the given <level> detected by <camera> 
					return camera(cmd[1]).updateLocks(Integer.parseInt(cmd[2]), cmd[3]);

				case "CLOCK":
					// Calls the logic clock commands to auto update time dependent variables
					CameraLogic c = camera(cmd[1]);
					c.clock();
					return "OK "+c.getLockCount();

				case "LOCKS":
					// Returns list of all cameras in case of premature system shutdown
					return camera(cmd[1]).getLocks();

				case "ADDLOCK":
					// ADDLOCK <camera> <pin> <level> <key>: restore a known lock, authorized by the camera key
					return camera(cmd[1]).restoreLock(Integer.parseInt(cmd[2]), Integer.parseInt(cmd[3]), cmd.length > 4 ? cmd[4] : null);
				
				case "NEWUSER":
					return (new NewUserRequest(cmd[1], cmd[2], cmd[3], cmd[4], cmd[5], cmd[6]).Execute());

				case "PULLLOG":
					return (new InformationRequest(cmd[1], cmd[2], InfoType.LOG).Execute());

				case "PULLUSERS":
					return (new InformationRequest(cmd[1], cmd[2], InfoType.USERS).Execute());

				case "PULLLOCKS":
					return (new InformationRequest(cmd[1], cmd[2], InfoType.LOCKS_STATUS).Execute());

				case "CHANGEPASSWORD":
					return (new CredentialsChange(cmd[1], cmd[2], cmd[3], cmd[4], CredentialsChangeType.PASSWORD_UPDATE).Execute());

				case "CHANGEUSERNAME":
					return (new CredentialsChange(cmd[1], cmd[2], cmd[3], cmd[4], CredentialsChangeType.USERNAME_UPDATE).Execute());

				case "CHANGERNAME":
					return (new CredentialsChange(cmd[1], cmd[2], cmd[3], cmd[4], CredentialsChangeType.NAME_UPDATE).Execute());

				case "SHUTDOWN":
					// Shuts down the java Python Bridge serever
					return "OK";
				
				default:
					// Invalid/misstyped command
					return "Error unknown command!";
			}
		}
		catch (Exception e)
		{
			// Unforseen error (Final failsafe)
			return "Error: "+e;
		}
	}

	private CameraLogic camera(String index)
	{
		// Retrieves the cameara object stored at the given index
		return GlobalFlags.interfaces.get(Integer.parseInt(index));
	}
}
