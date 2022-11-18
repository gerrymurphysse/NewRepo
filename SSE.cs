namespace CondorCCGUI{ 

    public class SSE    {
        public bool UseHttp { get; set; } 
        public string ApiHost { get; set; } 
        public int ApiPort { get; set; } 
        public string ApiPath { get; set; } 
        public Proxy Proxy { get; set; } 
    }

}