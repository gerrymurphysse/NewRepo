namespace CondorCCGUI{ 

    public class Heartbeat    {
        public string ID { get; set; } 
        public string Description { get; set; } 
        public int IntervalMinutes { get; set; } 
        public int TimeoutMinutes { get; set; } 
    }

}