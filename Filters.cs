using System.Collections.Generic; 
namespace CondorCCGUI{ 

    public class Filters    {
        public List<TimestampFilter> TimestampFilters { get; set; } 
        public List<object> KeywordFilters { get; set; } 
        public List<ObjectFilter> ObjectFilters { get; set; } 
        public List<object> PriorityFilters { get; set; } 
    }

}