package com.biometric.logic;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

public class PythonBridge implements Runnable
{
	public static final int PORT = 5050;
	private static final int BIND_ATTEMPTS = 10;   

	public void run()
	{
		ServerSocket server = null;
		for(int attempt=0; attempt<BIND_ATTEMPTS && server==null; attempt++)
		{
			try
			{
				server = new ServerSocket(PORT, 10, InetAddress.getLoopbackAddress());
			}
			catch (IOException e)
			{
				try
				{
					Thread.sleep(500);
				}
				catch (InterruptedException ie)
				{
					return;
				}
			}
		}
		if(server == null)
		{
			System.out.println("Python bridge failed to start: port "+PORT+" is in use");
			return;
		}

		try (ServerSocket s = server)
		{
			System.out.println("Python bridge listening on port "+PORT);
			while(true)
			{
				Socket python = s.accept();
				new Thread(() -> serve(python)).start();
			}
		}
		catch (Exception e)
		{
			System.out.println("Python bridge stopped: "+e);
		}
	}

	private void serve(Socket python)
	{
		try (python;
			BufferedReader in = new BufferedReader(new InputStreamReader(python.getInputStream()));
			PrintWriter out = new PrintWriter(python.getOutputStream(), true))
		{
			System.out.println("Python connected");
			String line;
			while((line = in.readLine()) != null)
			{
				String[] cmd = line.trim().split(" ");
				out.println(handle(cmd));
				if(cmd[0].equals("SHUTDOWN"))
				{
					System.out.println("Shutdown requested, exiting");
					System.exit(0);
				}
			}
		}
		catch (Exception e)
		{
			System.out.println("Python bridge error: "+e);
		}
		System.out.println("Python disconnected");
	}

	private String handle(String[] cmd)
	{
		try
		{
			switch(cmd[0])
			{
				case "NEW":
					CameraLogic newCamera = new CameraLogic();
					return ""+GlobalFlags.interfaces.indexOf(newCamera);
				case "KEY":
					return camera(cmd[1]).generateKey();
				case "ACCESS":   // ACCESS <camera> <key> <userId> <level>
					return camera(cmd[1]).access(cmd[2], Integer.parseInt(cmd[3]), Integer.parseInt(cmd[4]));
				case "UPDATE":   // UPDATE <camera> <level> <key>  (lowering only)
					return camera(cmd[1]).updateLocks(Integer.parseInt(cmd[2]), cmd[3]);
				case "CLOCK":
					CameraLogic c = camera(cmd[1]);
					c.clock();
					return "OK "+c.getLockCount();
				case "LOCKS":
					return camera(cmd[1]).getLocks();
				case "ADDLOCK":
					// ADDLOCK <camera> <pin> <level> <key>: restore a known lock, authorized by the camera key
					return camera(cmd[1]).restoreLock(Integer.parseInt(cmd[2]), Integer.parseInt(cmd[3]), cmd.length > 4 ? cmd[4] : null);
				case "SHUTDOWN":
					return "OK";
				default:
					return "Error unknown command!";
			}
		}
		catch (Exception e)
		{
			return "Error: "+e;
		}
	}

	private CameraLogic camera(String index)
	{
		return GlobalFlags.interfaces.get(Integer.parseInt(index));
	}
}
