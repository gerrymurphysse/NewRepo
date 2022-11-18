namespace CondorCCGUI{ 

    public class CC    {
        public bool UseHttp { get; set; } 
        public string UserName { get; set; } 
        public string Password { get; set; } 
        public string ApiHost { get; set; } 
        public int ApiPort { get; set; } 
        public int SystemId { get; set; } 
        public Proxy Proxy { get; set; } 
    }

}