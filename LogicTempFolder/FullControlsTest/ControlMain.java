import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;

public class ControlMain
{
	public static void main(String[] args)
	{
		boolean startedByPython = args.length > 0 && args[0].equals("--from-python");

		if(!startedByPython)
		{
			fight();
		}

		Thread bridge = new Thread(new PythonBridge());
		bridge.start();
	}

	private static void fight()
	{
		try (Socket old = new Socket(InetAddress.getLoopbackAddress(), PythonBridge.PORT);
			PrintWriter out = new PrintWriter(old.getOutputStream(), true);
			BufferedReader in = new BufferedReader(new InputStreamReader(old.getInputStream())))
		{
			old.setSoTimeout(2000);
			System.out.println("Another instance is running, asking it to shut down");
			out.println("SHUTDOWN");
			in.readLine();
		}
		catch (SocketTimeoutException e)
		{
			System.out.println("No reply to SHUTDOWN, waiting to see if the port frees up anyway");
		}
		catch (IOException e)
		{
			return;
		}

		for(int i=0; i<50; i++)   // up to 10 seconds
		{
			try (Socket probe = new Socket(InetAddress.getLoopbackAddress(), PythonBridge.PORT))
			{

			}
			catch (IOException e)
			{
				return;
			}
			try
			{
				Thread.sleep(200);
			}
			catch (InterruptedException e)
			{
				return;
			}
		}
	}
}
